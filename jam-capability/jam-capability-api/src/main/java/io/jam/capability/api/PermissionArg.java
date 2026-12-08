package io.jam.capability.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method parameter whose value is appended to the declared permission, producing scoped
 * permissions such as {@code tool:invoke:calculator}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface PermissionArg {

    int value() default 0;
}
