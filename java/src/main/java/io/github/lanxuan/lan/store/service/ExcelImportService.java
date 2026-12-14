package io.github.lanxuan.lan.store.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.lanxuan.lan.store.dao.ImportBatchDao;
import io.github.lanxuan.lan.store.dto.StoreDto.*;
import io.github.lanxuan.lan.store.entity.StoreRows.ImportBatch;
import io.github.lanxuan.lan.store.entity.StoreRows.SaleLine;
import io.github.lanxuan.lan.store.service.StoreAccess.Member;
import jakarta.validation.Validator;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;

import static io.github.lanxuan.lan.store.service.StoreRules.*;
import static io.github.lanxuan.lan.store.dto.StoreDto.MONEY_LIMIT;

@Service
@Profile("admin")
public class ExcelImportService {
    private static final String VERSION = "LAN-STORE/1";

    static {
        ZipSecureFile.setMaxEntrySize(20_000_000);
        ZipSecureFile.setMaxFileCount(128);
    }

    private final ImportBatchDao batches;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final SaleService sales;
    private final AuditService audit;
    private final ObjectMapper json;
    private final Validator validator;
    private final int maxRows;

    public ExcelImportService(ImportBatchDao batches, CatalogService catalog, InventoryService inventory, SaleService sales,
                              AuditService audit, ObjectMapper json, Validator validator, @Value("${lan.store.import-max-rows:1000}") int maxRows) {
        this.batches = batches;
        this.catalog = catalog;
        this.inventory = inventory;
        this.sales = sales;
        this.audit = audit;
        this.json = json;
        this.validator = validator;
        this.maxRows = maxRows;
    }

    public enum Template {
        ITEM("编码,名称,类型,单位", "WAX01,车蜡,MATERIAL,瓶"),
        PROJECT("编码,名称,参考售价(分)", "WASH01,标准洗车,3000"),
        CUSTOMER("会员编号,姓名,联系方式", "M001,示例会员,13800000000"),
        OPENING("物料编码,期初数量", "WAX01,12.500"),
        HISTORY("原始单号,消费时间,客户类型,会员编号,明细类型,档案编码,数量,成交单价(分),优惠(分),收款方式",
                "OLD-001,2026-01-01 10:00:00,GUEST,,SERVICE,WASH01,1,3000,0,CASH");

        final List<String> headers;
        final String example;

        Template(String headers, String example) {
            this.headers = List.of(headers.split(","));
            this.example = example;
        }
    }

    public record SheetRow(int number, List<String> values) {}
    public record RowError(int row, String field, String detail) {}
    public record BatchView(long id, String template, String state, int rows, int validRows, List<RowError> errors, LocalDateTime recordedAt) {}
    private record Historical(int row, String number, Long customerId, LocalDateTime occurredAt, String payment, long discount, SaleLine line) {}
    private record Operation(int row, Runnable execute) {}
    private record Plan(List<Operation> operations, List<RowError> errors) {}

    public byte[] template(Template template) throws IOException {
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("导入数据");
            var version = sheet.createRow(0);
            version.createCell(0).setCellValue(VERSION);
            version.createCell(1).setCellValue(template.name());
            var heading = sheet.createRow(1);
            var asText = workbook.createCellStyle();
            asText.setDataFormat(workbook.createDataFormat().getFormat("@"));
            for (int index = 0; index < template.headers.size(); index++) {
                heading.createCell(index).setCellValue(template.headers.get(index));
                sheet.setDefaultColumnStyle(index, asText);
                sheet.setColumnWidth(index, 21 * 256);
            }
            var guide = workbook.createSheet("填写说明");
            List<String> notes = List.of("请在第一个工作表的第 3 行起填写，保留版本与表头；本页示例不会导入。",
                    "除会员联系方式、散客会员编号外，其余列必填。编码仅支持字母、数字、点、下划线和短横线。",
                    "类型：GOODS 商品，MATERIAL 耗材，SERVICE 项目；会员 MEMBER，散客 GUEST。",
                    "时间填门店当地时间，格式 yyyy-MM-dd HH:mm:ss；金额填整数分，数量最多 3 位小数。",
                    "收款方式：CASH / WECHAT / ALIPAY / CARD / OTHER。历史导入不扣库存、不补发会员权益。",
                    "示例：" + template.example);
            for (int index = 0; index < notes.size(); index++) guide.createRow(index).createCell(0).setCellValue(notes.get(index));
            guide.setColumnWidth(0, 100 * 256);
            workbook.write(output);
            return output.toByteArray();
        }
    }

    @Transactional
    public BatchView preview(Member member, Template template, MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getOriginalFilename() == null || !file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw invalid("请上传非空的 .xlsx 模板文件");
        }
        byte[] bytes = file.getBytes();
        String fingerprint = digest(bytes);
        var known = batches.selectOne(StoreRules.<ImportBatch>scope(member.storeId()).eq("template", template.name()).eq("fingerprint", fingerprint));
        if (known != null) return view(member, known);
        var rows = read(template, bytes);
        var batch = new ImportBatch();
        batch.storeId = member.storeId();
        batch.actorId = member.actorId();
        batch.state = "PREVIEW";
        batch.template = template.name();
        batch.fingerprint = fingerprint;
        batch.payload = json.writeValueAsString(rows);
        batch.recordedAt = now();
        batches.insert(batch);
        return view(member, batch);
    }

    public List<BatchView> recent(Member member) {
        return batches.selectList(StoreRules.<ImportBatch>scope(member.storeId()).orderByDesc("id").last("LIMIT 30"))
                .stream().map(batch -> new BatchView(batch.id, batch.template, batch.state, rows(batch).size(), 0, List.of(), batch.recordedAt)).toList();
    }

    public BatchView get(Member member, long id) { return view(member, find(batches, member.storeId(), id)); }

    @Transactional
    public BatchView confirm(Member member, long id) {
        var batch = batches.selectOne(StoreRules.<ImportBatch>scope(member.storeId()).eq("id", id).last("FOR UPDATE"));
        if (batch == null) throw missing("导入批次不存在");
        if ("CONFIRMED".equals(batch.state)) return view(member, batch);
        var rows = rows(batch);
        var plan = plan(member, batch, rows);
        if (!plan.errors.isEmpty()) return result(batch, rows, plan.errors);
        for (var operation : plan.operations) operation.execute.run();
        batch.state = "CONFIRMED";
        var update = new ImportBatch();
        update.state = batch.state;
        batches.update(update, StoreRules.<ImportBatch>scope(member.storeId()).eq("id", id));
        audit.record(member, "EXCEL_IMPORT", id, batch.template + "，数据行数 " + rows.size());
        return result(batch, rows, List.of());
    }

    private BatchView view(Member member, ImportBatch batch) {
        var rows = rows(batch);
        return result(batch, rows, "CONFIRMED".equals(batch.state) ? List.of() : plan(member, batch, rows).errors);
    }

    private BatchView result(ImportBatch batch, List<SheetRow> rows, List<RowError> errors) {
        int errorsOnRows = (int) errors.stream().map(RowError::row).distinct().count();
        return new BatchView(batch.id, batch.template, batch.state, rows.size(), rows.size() - errorsOnRows, errors, batch.recordedAt);
    }

    private Plan plan(Member member, ImportBatch batch, List<SheetRow> rows) {
        var template = Template.valueOf(batch.template);
        var operations = new ArrayList<Operation>();
        var errors = new ArrayList<RowError>();
        var keys = new HashSet<String>();
        var history = new LinkedHashMap<String, List<Historical>>();
        for (var row : rows) {
            var value = row.values;
            String key = code(value.get(0));
            try {
                if (template != Template.HISTORY && !keys.add(key)) throw new CellFailure(template.headers.get(0), "同一文件中出现重复编码");
                Runnable execute = switch (template) {
                    case ITEM -> {
                        var input = validated(new ItemInput(key, value.get(1), value.get(2), value.get(3), 0, true));
                        if (catalog.itemByCode(member.storeId(), key) != null) throw new CellFailure("编码", "物料编码已存在");
                        yield () -> catalog.saveItem(member, null, input);
                    }
                    case PROJECT -> {
                        var input = validated(new ProjectInput(key, value.get(1), cents(value.get(2), "参考售价(分)"), null, 0, true));
                        if (catalog.projectByCode(member.storeId(), key) != null) throw new CellFailure("编码", "项目编码已存在");
                        yield () -> catalog.saveProject(member, null, input);
                    }
                    case CUSTOMER -> {
                        var input = validated(new CustomerInput(key, value.get(1), trim(value.get(2)), true));
                        if (catalog.customerByCode(member.storeId(), key) != null) throw new CellFailure("会员编号", "会员编号已存在");
                        yield () -> catalog.saveCustomer(member, null, input);
                    }
                    case OPENING -> {
                        var item = catalog.itemByCode(member.storeId(), key);
                        if (item == null || !item.enabled) throw new CellFailure("物料编码", "物料不存在或已停用");
                        if (inventory.hasMovements(member.storeId(), item.id)) throw new CellFailure("物料编码", "已有库存流水，不能再次录入期初");
                        var quantity = quantity(value.get(1), "期初数量", true);
                        var ref = "IMPORT-" + batch.id + "-" + row.number;
                        var input = validated(new StockInput(item.id, "OPENING", quantity, "Excel 期初导入", ref));
                        yield () -> inventory.stock(member, input, "EXCEL", ref);
                    }
                    case HISTORY -> {
                        var entry = history(member, row);
                        history.computeIfAbsent(entry.number, unused -> new ArrayList<>()).add(entry);
                        yield null;
                    }
                };
                if (execute != null) operations.add(new Operation(row.number, execute));
            } catch (CellFailure failure) {
                errors.add(new RowError(row.number, failure.field, failure.getMessage()));
            }
        }
        for (var group : history.values()) {
            var first = group.get(0);
            var lines = group.stream().map(Historical::line).toList();
            if (sales.hasHistory(member.storeId(), first.number)) {
                errors.add(new RowError(first.row, "原始单号", "历史消费单号已存在"));
            } else if (group.size() > 100) {
                errors.add(new RowError(first.row, "原始单号", "单张消费单不可超过 100 行"));
            } else if (group.stream().anyMatch(row -> !Objects.equals(row.customerId, first.customerId) || !row.occurredAt.equals(first.occurredAt)
                    || !row.payment.equals(first.payment) || row.discount != first.discount)) {
                group.forEach(row -> errors.add(new RowError(row.row, "单头字段", "同一原始单号的客户、时间、优惠和收款方式必须一致")));
            } else if (first.discount > lines.stream().mapToLong(line -> line.amountCents).sum()) {
                errors.add(new RowError(first.row, "优惠(分)", "优惠超过消费总额"));
            } else operations.add(new Operation(first.row, () -> sales.importHistory(member, batch.id, first.number,
                    first.customerId, first.occurredAt, first.payment, first.discount, lines)));
        }
        return new Plan(operations, errors);
    }

    private Historical history(Member member, SheetRow row) {
        var value = row.values;
        if (value.get(0).isBlank() || value.get(0).length() > 64) throw new CellFailure("原始单号", "原始单号须为 1 到 64 字符");
        LocalDateTime time;
        try { time = LocalDateTime.parse(value.get(1).replace(' ', 'T')); }
        catch (RuntimeException failure) { throw new CellFailure("消费时间", "请输入 yyyy-MM-dd HH:mm:ss 格式的时间"); }
        if (time.getYear() < 1900 || time.getYear() > 9999) throw new CellFailure("消费时间", "年份超出范围");
        Long customerId = null;
        if ("MEMBER".equals(value.get(2))) {
            var customer = catalog.customerByCode(member.storeId(), value.get(3));
            if (customer == null) throw new CellFailure("会员编号", "该会员不存在");
            customerId = customer.id;
        } else if (!"GUEST".equals(value.get(2)) || !value.get(3).isBlank()) throw new CellFailure("客户类型", "使用 MEMBER 或 GUEST，散客不填会员编号");
        var line = new SaleLine();
        line.kind = value.get(4);
        line.quantity = quantity(value.get(6), "数量", false);
        line.priceCents = cents(value.get(7), "成交单价(分)");
        line.commissionCents = 0L;
        if ("SERVICE".equals(line.kind)) {
            var project = catalog.projectByCode(member.storeId(), value.get(5));
            if (project == null) throw new CellFailure("档案编码", "项目不存在");
            line.referenceId = project.id;
            line.name = project.name;
            line.unit = "次";
        } else {
            var item = catalog.itemByCode(member.storeId(), value.get(5));
            if (item == null || !item.kind.equals(line.kind)) throw new CellFailure("档案编码", "物料不存在或明细类型不匹配");
            if ("MATERIAL".equals(line.kind) && line.priceCents != 0) throw new CellFailure("成交单价(分)", "领用耗材的成交单价必须为零");
            line.referenceId = item.id;
            line.name = item.name;
            line.unit = item.unit;
        }
        line.amountCents = SaleService.amount(line.quantity, line.priceCents);
        if (!List.of("CASH", "WECHAT", "ALIPAY", "CARD", "OTHER").contains(value.get(9))) throw new CellFailure("收款方式", "收款方式无效");
        return new Historical(row.number, code(value.get(0)), customerId, time, value.get(9), cents(value.get(8), "优惠(分)"), line);
    }

    private List<SheetRow> read(Template template, byte[] bytes) {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            if (workbook.getNumberOfSheets() == 0 || workbook.isMacroEnabled() || !workbook.getExternalLinksTable().isEmpty()) throw invalid("工作簿不能含宏或外部链接");
            var sheet = workbook.getSheetAt(0);
            if (sheet.getLastRowNum() > maxRows + 1) throw invalid("文件超过最大数据行数：" + maxRows);
            var format = new DataFormatter(Locale.ROOT);
            Row version = sheet.getRow(0);
            if (version == null || !VERSION.equals(value(format, version, 0)) || !template.name().equals(value(format, version, 1))) throw invalid("模板版本或类型不正确");
            Row headers = sheet.getRow(1);
            for (int index = 0; index < template.headers.size(); index++) {
                if (headers == null || !template.headers.get(index).equals(value(format, headers, index))) throw invalid("模板表头与所选类型不匹配");
            }
            var rows = new ArrayList<SheetRow>();
            for (Row row : sheet) {
                if (row.getRowNum() < 2) continue;
                if (row.getLastCellNum() > template.headers.size()) throw invalid("第 " + (row.getRowNum() + 1) + " 行存在模板外列");
                var values = new ArrayList<String>();
                for (int index = 0; index < template.headers.size(); index++) values.add(value(format, row, index));
                if (values.stream().anyMatch(value -> !value.isBlank())) rows.add(new SheetRow(row.getRowNum() + 1, values));
            }
            if (rows.isEmpty()) throw invalid("模板中没有可导入的数据行");
            return rows;
        } catch (ResponseStatusException failure) {
            throw failure;
        } catch (IOException | RuntimeException failure) {
            throw invalid("无法读取工作簿，请使用系统提供的 .xlsx 模板");
        }
    }

    private String value(DataFormatter format, Row row, int column) {
        var cell = row.getCell(column);
        if (cell == null) return "";
        if (cell.getCellType() == CellType.FORMULA || cell.getCellType() == CellType.ERROR) throw invalid("第 " + (row.getRowNum() + 1) + " 行第 " + (column + 1) + " 列不能包含公式或错误值");
        String text = format.formatCellValue(cell).strip();
        if (text.length() > 250) throw invalid("第 " + (row.getRowNum() + 1) + " 行存在超长文本");
        return text;
    }

    private List<SheetRow> rows(ImportBatch batch) {
        try { return json.readValue(batch.payload, new TypeReference<>() {}); }
        catch (JsonProcessingException failure) { throw conflict("批次记录已损坏，请重新准备模板"); }
    }

    private long cents(String value, String field) {
        try {
            long amount = Long.parseLong(value);
            if (amount >= 0 && amount <= MONEY_LIMIT) return amount;
        } catch (NumberFormatException ignored) { }
        throw new CellFailure(field, "请输入有效的非负整数分");
    }

    private BigDecimal quantity(String value, String field, boolean allowZero) {
        if (value.matches("[0-9]{1,6}(\\.[0-9]{1,3})?")) {
            var amount = new BigDecimal(value);
            if (allowZero || amount.signum() > 0) return amount;
        }
        throw new CellFailure(field, "请输入有效数量，小数最多 3 位");
    }

    private <Data> Data validated(Data data) {
        var failures = validator.validate(data);
        if (!failures.isEmpty()) {
            var field = failures.iterator().next();
            throw new CellFailure(field.getPropertyPath().toString(), field.getMessage());
        }
        return data;
    }

    private String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
    }

    private static final class CellFailure extends RuntimeException {
        private final String field;
        private CellFailure(String field, String reason) { super(reason); this.field = field; }
    }
}
