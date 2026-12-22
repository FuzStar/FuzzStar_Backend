package com.fuzstar.backend.common.feature;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireFeature {
    /** Key in system_configs, e.g. feature.gallery.enabled */
    String configKey();
    /** Optional feature code checked against user_penalties.restricted_features, e.g. CREATE_ARTWORK */
    String penaltyFeature() default "";
    /** Whether this endpoint writes public content and should be blocked when user is MUTED */
    boolean blockWhenMuted() default false;
}
