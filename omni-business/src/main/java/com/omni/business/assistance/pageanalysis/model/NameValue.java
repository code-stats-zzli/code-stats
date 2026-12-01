package com.omni.business.assistance.pageanalysis.model;

/** 请求头 / Cookie 的键值对（值已按需脱敏）。 */
public class NameValue {

    public String name = "";
    public String value = "";

    public NameValue() {}

    public NameValue(String name, String value) {
        this.name = name == null ? "" : name;
        this.value = value == null ? "" : value;
    }
}
