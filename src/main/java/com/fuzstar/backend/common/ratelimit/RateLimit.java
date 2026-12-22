package com.fuzstar.backend.common.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    String configKey() default "ratelimit.default_per_minute";
    Scope scope() default Scope.USER_OR_IP;

    enum Scope {
        IP, USER_OR_IP
    }
}
