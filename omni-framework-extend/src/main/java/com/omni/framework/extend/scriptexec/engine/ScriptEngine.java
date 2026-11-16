package com.omni.framework.extend.scriptexec.engine;


import java.util.Map;

public interface ScriptEngine {
    String execute(Map<String, Object> params) throws Exception;

}