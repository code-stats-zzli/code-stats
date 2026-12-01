package com.omni.business.assistance.officesuite.parse;

import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.model.SuiteDoc;
import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.spring.annotation.Component;
import org.apache.poi.ss.usermodel.*;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/** Excel 解析器：每个 sheet → 一个标题块 + 一个表格块。 */
@Component
public class XlsxParser implements DocParser {
    static { ParserRegistry.register(new XlsxParser()); }

    @Override public SuiteFormat format() { return SuiteFormat.XLSX; }

    @Override
    public SuiteDoc parse(byte[] bytes) throws Exception {
        SuiteDoc doc = new SuiteDoc();
        doc.setSourceFormat("xlsx");
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            int sheets = wb.getNumberOfSheets();
            doc.setTitle(sheets > 0 ? wb.getSheetName(0) : "工作簿");
            DataFormatter fmt = new DataFormatter();
            for (int s = 0; s < sheets; s++) {
                Sheet sheet = wb.getSheetAt(s);
                if (sheets > 1) doc.add(SuiteBlock.heading(2, sheet.getSheetName()));
                List<List<String>> rows = new ArrayList<>();
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (Cell cell : row) cells.add(fmt.formatCellValue(cell));
                    rows.add(cells);
                }
                doc.add(SuiteBlock.table(rows, !rows.isEmpty()));
            }
            doc.getMeta().put("sheets", sheets);
            doc.getMeta().put("sheetNames", sheetNames(wb));
        }
        return doc;
    }

    private List<String> sheetNames(Workbook wb) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < wb.getNumberOfSheets(); i++) names.add(wb.getSheetName(i));
        return names;
    }
}
