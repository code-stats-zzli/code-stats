package com.omni.framework.ext.zprobe.model;

/** 认证方式：探测到的机制，不等于账号可登录。 */
public enum AuthMode {
    NO_AUTH,
    PASSWORD_PLAINTEXT,
    PASSWORD_CHALLENGE,
    PASSWORD_CACHED,
    PUBLIC_KEY,
    KERBEROS,
    LDAP_SIMPLE,
    LDAP_SASL,
    OAUTH2,
    SAML,
    CAS,
    FORM_LOGIN,
    BASIC,
    NTLM,
    MFA_REQUIRED,
    UNKNOWN
}
