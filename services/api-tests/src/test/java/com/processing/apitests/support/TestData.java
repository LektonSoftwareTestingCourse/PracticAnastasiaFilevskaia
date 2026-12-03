package com.processing.apitests.support;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Фабрика уникальных идентификаторов: каждый тест создаёт свои STAN, RRN, PAN, merchantId.
 */
public final class TestData {

    /** BIN-ы из таблицы маршрутизации Switch и bin_issuers Card Management. */
    public static final String BIN = "400000";
    public static final String BIN_ISSUER = "ISS001";
    /** BIN, которого нет в таблице маршрутизации Switch (application.yml switch.bin-routing). */
    public static final String UNROUTED_BIN = "510000";

    private TestData() {
    }

    public static String digits(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ThreadLocalRandom.current().nextInt(10));
        }
        return sb.toString();
    }

    public static String stan() {
        return digits(6);
    }

    public static String rrn() {
        return digits(12);
    }

    /** PAN с заданным BIN, которого заведомо нет в Card Management (10 случайных цифр). */
    public static String panWithBin(String bin) {
        return bin + digits(16 - bin.length());
    }

    /** PAN для записей, отправляемых напрямую в Logger: префикс 9 не пересекается с картами СМП. */
    public static String loggerOnlyPan() {
        return "9" + digits(15);
    }

    /** Уникальный merchantId ровно из 15 символов (String(15) по спецификации). */
    public static String merchantId() {
        return "MAPI" + digits(11);
    }

    /** Уникальный terminalId ровно из 8 символов (String(8) по спецификации). */
    public static String terminalId() {
        return "TAPI" + digits(4);
    }

    public static String cardholderName() {
        StringBuilder sb = new StringBuilder("API TEST ");
        for (int i = 0; i < 6; i++) {
            sb.append((char) ('A' + ThreadLocalRandom.current().nextInt(26)));
        }
        return sb.toString();
    }

    public static String uuid() {
        return UUID.randomUUID().toString();
    }

    public static String now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    /** Момент внутри указанного дня UTC в формате ISO 8601. */
    public static String at(LocalDate date, int hour) {
        return date.atStartOfDay(ZoneOffset.UTC).plusHours(hour).toInstant().toString();
    }
}
