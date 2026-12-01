package com.omni.framework.tomcat;

import com.omni.framework.jdbc.DataSourceUtils;
import com.omni.framework.spring.config.ConfigLoader;
import com.omni.framework.tomcat.connector.Connector;
import com.omni.framework.tomcat.container.*;
import com.omni.framework.tomcat.filter.Filter;
import com.omni.framework.tomcat.listener.ContextListenerDemo;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

public class Catalina {
    private static final Logger log = LoggerFactory.getLogger(Catalina.class);
    private Server server;

    public void load() {
        StandardServer server = new StandardServer();
        StandardService service = new StandardService();
        service.setName("Catalina");
        server.addService(service);

        int port = Integer.parseInt(ConfigLoader.getProperty("server.port", "28080"));
        Connector connector = new Connector(port);
        service.setConnector(connector);
        connector.setService(service);

        StandardEngine engine = new StandardEngine();
        engine.setName("Engine");
        engine.setDefaultHost("localhost");
        service.setEngine(engine);

        StandardHost host = new StandardHost();
        host.setName("localhost");
        host.setAppBase("webapps");
        engine.addChild(host);

        String contextPath = ConfigLoader.getProperty("context.path", "/omni");
        StandardContext context = new StandardContext();
        context.setName(contextPath);
        context.setDocBase("webapps/demo");
        context.setParentClassLoader(Thread.currentThread().getContextClassLoader());
        host.addChild(context);
        context.addLifecycleListener(new ContextListenerDemo());

        String servletClassName = ConfigLoader.getProperty("servlet.class",
                "com.omni.framework.spring.mvc.DispatcherServlet");
        StandardWrapper wrapper = new StandardWrapper();
        wrapper.setName("dispatcher");
        wrapper.setServletClass(servletClassName);
        context.addChild(wrapper);
        context.addServletMapping("/*", wrapper.getName());

        // 过滤器按配置反射注册：框架只提供机制，具体认证属于业务功能
        String filterClasses = ConfigLoader.getProperty("server.filters",
                "com.omni.business.assistance.auth.filter.AuthFilter");
        if (filterClasses != null && !filterClasses.trim().isEmpty()) {
            for (String className : filterClasses.split(",")) {
                String cn = className.trim();
                if (cn.isEmpty()) continue;
                try {
                    Filter filter = (Filter) Class.forName(cn).getDeclaredConstructor().newInstance();
                    context.addFilter(filter, cn.substring(cn.lastIndexOf('.') + 1));
                    log.info("已注册过滤器: {}", cn);
                } catch (Exception e) {
                    log.warn("注册过滤器失败: " + cn + " -> " + e.getMessage());
                }
            }
        }

        this.server = server;
    }

    public void start() {
        server.init();
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop();
            server.destroy();
        }
    }
}