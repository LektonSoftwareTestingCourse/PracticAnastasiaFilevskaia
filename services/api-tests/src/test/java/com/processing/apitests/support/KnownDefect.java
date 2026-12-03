package com.processing.apitests.support;

import org.junit.jupiter.api.Tag;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Тест проверяет поведение по контракту, а реализация ему не соответствует.
 * Такой тест красный; идентификатор дефекта — из docs/practice-5/api-test-report.md, раздел 4.
 * По умолчанию исключён из прогона (excludedGroups), запускается профилем -P api-tests,known-defects.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Tag("known-defect")
public @interface KnownDefect {
    /** Идентификатор дефекта, например "D1". */
    String value();
}
