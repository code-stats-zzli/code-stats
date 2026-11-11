package com.omni.framework.ext.swag.annotation;

import java.lang.annotation.*;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiModule {
    String value();          // 模块名称
    String description() default "";
}