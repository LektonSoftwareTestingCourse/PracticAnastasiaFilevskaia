package com.processing.apitests.support;

import org.hamcrest.BaseMatcher;
import org.hamcrest.Description;
import org.hamcrest.Matcher;

import java.math.BigDecimal;

/**
 * Сравнение денежных сумм независимо от того, как число пришло в JSON (100000, 100000.0, 1E+5).
 */
public final class Money {

    private Money() {
    }

    public static Matcher<Object> eq(long expected) {
        return new BaseMatcher<>() {
            @Override
            public boolean matches(Object actual) {
                return actual instanceof Number number
                        && new BigDecimal(number.toString()).compareTo(BigDecimal.valueOf(expected)) == 0;
            }

            @Override
            public void describeTo(Description description) {
                description.appendText("сумма в минорных единицах ").appendValue(expected);
            }
        };
    }

    public static BigDecimal of(Object jsonValue) {
        return new BigDecimal(String.valueOf(jsonValue));
    }
}
