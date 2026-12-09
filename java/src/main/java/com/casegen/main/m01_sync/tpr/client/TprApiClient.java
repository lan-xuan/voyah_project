package com.casegen.main.m01_sync.tpr.client;

import com.casegen.main.m01_sync.tpr.dto.ReviewTaskDetail;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskPage;
import com.casegen.main.m01_sync.tpr.dto.ReviewTaskQuery;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.casegen.main.m01_sync.tpr.client.TprApiException.Kind.NOT_CONFIGURED;
import static com.casegen.main.m01_sync.tpr.client.TprApiException.Kind.NOT_FOUND;
import static com.casegen.main.m01_sync.tpr.client.TprApiException.Kind.TIMEOUT;
import static com.casegen.main.m01_sync.tpr.client.TprApiException.Kind.UPSTREAM_ERROR;

@Component
public class TprApiClient {
    private static final String DEFAULT_TASKS_URL =
            "https://hav4xarv6k.feishuapp.com/app/app_17k8rrc4e8b/openapi/review-tasks";
    private static final String DEFAULT_API_TOKEN = "rpRWXp6MVIYJ09kCeNhgLRjxs05LKHqj0lj6TUD03-4";
    private static final int DEFAULT_TIMEOUT_SECONDS = 10;
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

    private final ObjectMapper json;
    private final HttpClient client;
    private final String endpoint;
    private final String token;
    private final Duration timeout;

    public TprApiClient(ObjectMapper json,
                        @Value("${tpr.api.url:" + DEFAULT_TASKS_URL + "}") String endpoint,
                        @Value("${tpr.api.token:" + DEFAULT_API_TOKEN + "}") String token,
                        @Value("${tpr.api.timeout-seconds:" + DEFAULT_TIMEOUT_SECONDS + "}") int timeoutSeconds) {
        URI uri = URI.create(endpoint.strip());
        String host = uri.getHost();
        boolean secure = "https".equalsIgnoreCase(uri.getScheme());
        boolean loopback = "http".equalsIgnoreCase(uri.getScheme())
                && host != null && LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT));
        if (host == null || (!secure && !loopback) || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("tpr.api.url must be an HTTPS endpoint or local HTTP endpoint.");
        }
        if (timeoutSeconds < 1) {
            throw new IllegalArgumentException("tpr.api.timeout-seconds must be positive.");
        }
        this.endpoint = uri.toASCIIString().replaceAll("/+$", "");
        this.token = token.strip();
        if (this.token.chars().anyMatch(character -> character < 33 || character > 126)) {
            throw new IllegalArgumentException("tpr.api.token must contain only the API key.");
        }
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.client = HttpClient.newBuilder().connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER).build();
        this.json = json;
    }

    public ReviewTaskPage queryPage(ReviewTaskQuery query) {
        String filters = query.filters().entrySet().stream()
                .map(entry -> "&" + encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining());
        URI url = URI.create(endpoint + "?page=" + query.page() + "&pageSize=" + query.pageSize() + filters);
        ReviewTaskPage result = request(url, ReviewTaskPage.class, false);
        if (result.items() == null || result.items().stream().anyMatch(Objects::isNull)
                || result.total() == null || result.total() < 0
                || !Objects.equals(result.page(), query.page())
                || !Objects.equals(result.pageSize(), query.pageSize())) {
            throw new TprApiException(UPSTREAM_ERROR, "TPR API returned invalid pagination data.");
        }
        return result;
    }

    public ReviewTaskDetail queryDetail(String tprNo) {
        URI url = URI.create(endpoint + "/" + encode(tprNo));
        ReviewTaskDetail result = request(url, ReviewTaskDetail.class, true);
        if (result.issue() == null || !tprNo.equals(result.issue().path("tprNo").asText())
                || result.improvements() == null || result.improvements().stream().anyMatch(Objects::isNull)) {
            throw new TprApiException(UPSTREAM_ERROR, "TPR API returned invalid detail data.");
        }
        return result;
    }

    private <T> T request(URI url, Class<T> responseType, boolean detail) {
        if (token.isEmpty()) {
            throw new TprApiException(NOT_CONFIGURED, "Configure tpr.api.token (TPR_API_TOKEN).");
        }
        HttpRequest request = HttpRequest.newBuilder(url).timeout(timeout)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET().build();
        HttpResponse<String> response = send(request);
        int status = response.statusCode();
        if (status == 404 && detail) {
            throw new TprApiException(NOT_FOUND, "TPR review task was not found.");
        }
        if (status != 200) {
            throw new TprApiException(UPSTREAM_ERROR, "TPR API returned HTTP " + status + ".");
        }
        try {
            T payload = json.readValue(response.body(), responseType);
            if (payload == null) {
                throw new TprApiException(UPSTREAM_ERROR, "TPR API returned an empty response.");
            }
            return payload;
        } catch (JsonProcessingException exception) {
            throw new TprApiException(UPSTREAM_ERROR, "TPR API returned invalid JSON.");
        }
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status != 429 && (status < 500 || status >= 600)) {
                    return response;
                }
            } catch (IOException exception) {
                // Retry one transient transport failure or timeout.
            }
            Thread.sleep(1_000);
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException exception) {
            throw new TprApiException(TIMEOUT, "TPR API timed out.");
        } catch (IOException exception) {
            throw new TprApiException(UPSTREAM_ERROR, "Could not reach the TPR API.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TprApiException(UPSTREAM_ERROR, "TPR API request was interrupted.");
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
