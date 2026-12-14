package io.github.lanxuan.lan.store.controller;

import io.github.lanxuan.lan.admin.AdminActor;
import io.github.lanxuan.lan.store.service.ExcelImportService;
import io.github.lanxuan.lan.store.service.ExcelImportService.*;
import io.github.lanxuan.lan.store.service.StoreAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@Profile("admin")
@RequestMapping("/api/stores/{storeId}/imports")
public class ImportController {
    private final StoreAccess access;
    private final ExcelImportService excel;

    public ImportController(StoreAccess access, ExcelImportService excel) {
        this.access = access;
        this.excel = excel;
    }

    @GetMapping("/templates/{template}")
    public ResponseEntity<byte[]> template(HttpServletRequest request, @PathVariable long storeId, @PathVariable Template template) throws IOException {
        access.owner(AdminActor.from(request), storeId);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=LAN-" + template.name() + "-v1.xlsx")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(excel.template(template));
    }

    @GetMapping
    public List<BatchView> recent(HttpServletRequest request, @PathVariable long storeId) { return excel.recent(access.owner(AdminActor.from(request), storeId)); }

    @GetMapping("/{id}")
    public BatchView get(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id) {
        return excel.get(access.owner(AdminActor.from(request), storeId), id);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BatchView preview(HttpServletRequest request, @PathVariable long storeId, @RequestParam Template template,
                             @RequestParam MultipartFile file) throws IOException {
        return excel.preview(access.owner(AdminActor.from(request), storeId), template, file);
    }

    @PostMapping("/{id}/confirm")
    public BatchView confirm(HttpServletRequest request, @PathVariable long storeId, @PathVariable long id) {
        return excel.confirm(access.owner(AdminActor.from(request), storeId), id);
    }
}
