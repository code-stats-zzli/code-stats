package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.ExportRequest;
import com.omni.business.assistance.officesuite.model.SuiteDoc;
import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.ext.converter.ConvertResult;

/** 文档导出器：把 SuiteDoc 或前端元素导出为某格式。 */
public interface DocExporter {
    SuiteFormat format();
    ConvertResult export(SuiteDoc doc, ExportRequest req) throws Exception;
}
