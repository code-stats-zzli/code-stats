package com.omni.business.assistance.officesuite.parse;

import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.business.assistance.officesuite.model.SuiteDoc;

/** 文档解析器：把某格式的字节流解析为统一 SuiteDoc。 */
public interface DocParser {
    SuiteFormat format();
    SuiteDoc parse(byte[] bytes) throws Exception;
}
