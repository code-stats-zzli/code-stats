package com.omni.framework.ext.zprobe.web;

import com.omni.framework.ext.zprobe.conn.HttpResponse;
import com.omni.framework.ext.zprobe.conn.ProbeConnection;
import com.omni.framework.ext.zprobe.model.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** L4.3 深度探测：只提交一次明显无效凭证，观察错误结构是否可枚举。 */
public final class ErrorDiffProbe {

    private ErrorDiffProbe() {}

    public static WebFingerprint probe(ProbeConnection conn, String loginPath,
                                       String userField, String passField) throws IOException {
        HttpResponse resp = conn.httpPost(loginPath, Map.of(
                userField, "__zprobe_nonexistent_user__",
                passField, "__zprobe_invalid_pass__"));
        String body = resp.body();
        boolean enumerable = body.matches("(?s).*(用户不存在|user not found|does not exist|unknown user).*");
        return new WebFingerprint(
                AuthMode.FORM_LOGIN, CredentialType.USERNAME_PASSWORD, null,
                List.of("password", "error-diff"), 0.55, true,
                List.of(Evidence.of("L4.3", "http:post",
                        "错误响应" + (enumerable ? "区分用户名存在性" : "不区分用户名"), body)));
    }
}
