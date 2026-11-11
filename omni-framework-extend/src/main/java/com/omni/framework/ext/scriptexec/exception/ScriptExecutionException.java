package com.omni.framework.ext.scriptexec.exception;

public class ScriptExecutionException extends RuntimeException {
    public ScriptExecutionException(String message) { super(message); }
    public ScriptExecutionException(String message, Throwable cause) { super(message, cause); }
}