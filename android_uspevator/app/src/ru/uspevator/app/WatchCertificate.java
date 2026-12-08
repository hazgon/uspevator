package ru.uspevator.app;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.cert.*;
import java.security.interfaces.ECPublicKey;
import java.util.zip.*;

/** Reads only the public signer's certificate from Assistant's signed Fit 3 APP/HAP. */
final class WatchCertificate {
    private static final int LIMIT = 8 * 1024 * 1024;
    private static final String MARKER = "hw signed app   1000";

    private WatchCertificate() {}

    static ECPublicKey read(InputStream input) throws Exception {
        byte[] file = bounded(input, LIMIT);
        if (file.length >= 4 && file[0] == 'P' && file[1] == 'K')
            file = packageCertificate(file, 0);
        for (Certificate cert :
                CertificateFactory.getInstance("X.509")
                        .generateCertificates(new ByteArrayInputStream(file))) {
            if (((X509Certificate) cert).getBasicConstraints() >= 0
                    || !(cert.getPublicKey() instanceof ECPublicKey)) continue;
            ECPublicKey ec = (ECPublicKey) cert.getPublicKey();
            if (ec.getParams().getCurve().getField().getFieldSize() == 256) return ec;
        }
        throw new IOException("Сертификат подписанта EC P-256 не найден.");
    }

    private static byte[] bounded(InputStream in, int budget) throws IOException {
        if (in == null) throw new IOException("Файл недоступен.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        for (int n; (n = in.read(chunk)) != -1; ) {
            if (n > budget - out.size()) throw new IOException("Файл больше 8 МиБ.");
            out.write(chunk, 0, n);
        }
        return out.toByteArray();
    }

    private static byte[] packageCertificate(byte[] source, int level) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(source))) {
            ZipEntry e;
            int entries = 0, budget = LIMIT;
            while ((e = zip.getNextEntry()) != null && ++entries <= 192) {
                if ("signed.bin".equals(e.getName())) {
                    byte[] bin = bounded(zip, budget);
                    int footer = bin.length - 32;
                    if (footer < 16
                            || !MARKER.equals(
                                    new String(bin, footer, 20, StandardCharsets.US_ASCII)))
                        throw new IOException("Неизвестный формат подписи часов.");
                    ByteBuffer b = ByteBuffer.wrap(bin);
                    int nameLength = b.getInt(1);
                    if (bin[0] != (byte) 0xbe
                            || nameLength < 1
                            || nameLength > footer - 5
                            || !"su.abashkin.uspevator"
                                    .equals(new String(bin, 5, nameLength, StandardCharsets.UTF_8)))
                        throw new IOException("Нужен подписанный пакет Успеватора для Fit 3.");
                    int size = b.getInt(footer + 20);
                    if (size < 48 || size > bin.length)
                        throw new IOException("Неверная длина подписи.");
                    int start = bin.length - size;
                    if ((bin[start] & 255) != 2 || b.getInt(start + 4) != start + 16)
                        throw new IOException("Неверное смещение профиля.");
                    int signed = b.getInt(start + 12);
                    if (signed < start + 16 || signed >= footer)
                        throw new IOException("Отсутствует блок сертификата.");
                    return java.util.Arrays.copyOfRange(bin, signed, footer);
                }
                if (level == 0 && e.getName().endsWith(".hap"))
                    return packageCertificate(bounded(zip, budget), 1);
                // Discard unknown entries through a bounded reader too.
                if (!e.isDirectory()) budget -= bounded(zip, budget).length;
            }
        }
        throw new IOException(
                "Выберите пакет после подписи в Watch Assistant или публичный сертификат.");
    }
}
