package io.github.lanxuan.lan;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@SpringBootApplication(
        scanBasePackages = {"io.github.lanxuan.lan", "com.casegen.main.m01_sync.tpr"},
        exclude = {DataSourceAutoConfiguration.class, SecurityAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class})
public class Main {
    public static void main(String[] args) {
        Path config = Path.of("java", "src", "main", "resources", "application.yml");
        if (!Files.isRegularFile(config)) {
            config = Path.of("src", "main", "resources", "application.yml");
        }
        String location = Files.isRegularFile(config)
                ? config.toAbsolutePath().normalize().toUri().toString()
                : "classpath:/application.yml";
        SpringApplication application = new SpringApplication(Main.class);
        application.setDefaultProperties(Map.of("spring.config.location", location));
        application.run(args);
    }
}
