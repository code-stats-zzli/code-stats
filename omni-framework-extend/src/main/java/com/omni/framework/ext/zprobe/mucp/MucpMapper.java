package com.omni.framework.ext.zprobe.mucp;

import com.omni.framework.ext.zprobe.model.AuthMode;
import com.omni.framework.ext.zprobe.model.Evidence;
import com.omni.framework.ext.zprobe.model.ZenithResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** zprobe → MUCP ProbeVerdict 的字段映射（单一真相，供插件与演示共用）。 */
public final class MucpMapper {

    private static final Map<String, String[]> BINDING = new LinkedHashMap<>();
    static {
        BINDING.put("mysql", new String[]{"database-connector", "mysql"});
        BINDING.put("mariadb", new String[]{"database-connector", "mariadb"});
        BINDING.put("postgresql", new String[]{"database-connector", "postgresql"});
        BINDING.put("mongodb", new String[]{"database-connector", "mongodb"});
        BINDING.put("redis", new String[]{"database-connector", "redis"});
        BINDING.put("ssh", new String[]{"ssh-connector", "linux"});
        BINDING.put("smtp", new String[]{"mail-connector", "generic-smtp"});
        BINDING.put("imap", new String[]{"mail-connector", "generic-imap"});
        BINDING.put("pop3", new String[]{"mail-connector", "generic-pop3"});
        BINDING.put("http", new String[]{"web-connector", "generic-http"});
        BINDING.put("https", new String[]{"web-connector", "generic-https"});
        BINDING.put("elasticsearch", new String[]{"web-connector", "generic-http"});
    }

    private MucpMapper() {}

    /** zprobe AuthMode → MUCP authStrategies.id。 */
    public static String authStrategy(AuthMode mode) {
        return switch (mode) {
            case BASIC -> "basic";
            case NO_AUTH -> "none";
            case OAUTH2 -> "oauth2-demo";
            case FORM_LOGIN, CAS, SAML, MFA_REQUIRED -> "form-cookie";
            default -> "password";
        };
    }

    /** 生成可直接观察的映射快照（REST 演示用）。 */
    public static Map<String, Object> preview(ZenithResult result) {
        String type = result.service().serviceType();
        String[] binding = BINDING.get(type);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("probeId", "zprobe:" + type);
        out.put("connectorId", binding == null ? null : binding[0]);
        out.put("systemKey", binding == null ? type : binding[1]);
        out.put("version", result.service().version());
        out.put("protocol", result.service().implementation()
                + (result.auth().mechanism() == null ? "" : " / " + result.auth().mechanism()));
        out.put("confidence", (int) Math.round(result.overallConfidence() * 100));
        out.put("needsCredential", result.auth().mode() != AuthMode.NO_AUTH);
        out.put("recognized", binding != null);
        List<String> capabilities = new ArrayList<>();
        capabilities.add("auth=" + authStrategy(result.auth().mode()));
        capabilities.add("bestEffort=" + result.bestEffort());
        capabilities.add("clarity=" + result.auth().clarity());
        out.put("capabilities", capabilities);
        out.put("evidence", evidence(result));
        return out;
    }

    private static String evidence(ZenithResult result) {
        StringBuilder sb = new StringBuilder("zprobe[" + result.service().serviceType() + "/"
                + result.auth().mode() + "]");
        for (Evidence e : result.evidence()) {
            sb.append(" | ").append(e.layer()).append(":").append(e.summary());
        }
        return sb.toString();
    }
}
