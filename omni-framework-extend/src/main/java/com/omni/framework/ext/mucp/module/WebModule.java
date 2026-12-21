package com.omni.framework.ext.mucp.module;

import com.omni.framework.ext.mucp.auth.AuthStrategy;
import com.omni.framework.ext.mucp.auth.support.DefaultAuthStrategies;
import com.omni.framework.ext.mucp.driver.MucpDriver;
import com.omni.framework.ext.mucp.driver.builtin.BuiltinWebDriver;

/** Web 域声明：连接器身份 + 驱动 + 默认授权（表单 Cookie）。型号清单在目录数据里。 */
public final class WebModule implements ConnectorModule {

    @Override
    public String connector() {
        return "web-connector";
    }

    @Override
    public String defaultSystem() {
        return "generic-http";
    }

    @Override
    public MucpDriver driver() {
        return new BuiltinWebDriver();
    }

    @Override
    public AuthStrategy auth() {
        return DefaultAuthStrategies.FORM_COOKIE;
    }
}
