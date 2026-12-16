package com.omni.framework.zprobe.model;

/** 需要的凭据形态。 */
public enum CredentialType {
    USERNAME_PASSWORD,
    PASSWORD_ONLY,
    EMAIL,
    CERTIFICATE,
    API_KEY,
    ANONYMOUS,
    UNKNOWN
}
