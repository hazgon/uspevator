package com.watch.assistant.bridge;

import com.wlaz.P7b;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import java.util.zip.*;
import ru.uspevator.fit3.BridgeContract;

final class WatchCertificate {
    private static final int LIMIT = 8 * 1024 * 1024;
    private static final byte[] MARKER = "hw signed app   1000".getBytes(StandardCharsets.US_ASCII);
    private WatchCertificate() {}

    /** Watch Assistant delivers a HAP containing one signed.bin, including a Huawei profile and signer CMS. */
    static ECPublicKey read(InputStream input) throws Exception {
        if (input == null) throw new IOException("Missing HAP");
        byte[] binary;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry = zip.getNextEntry();
            if (entry == null || !"signed.bin".equals(entry.getName()) || entry.getSize() > LIMIT)
                throw new IOException("Not a signed watch HAP");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            for (int n; (n = zip.read(chunk)) != -1;) {
                if (n > LIMIT - out.size()) throw new IOException("HAP exceeds size limit");
                out.write(chunk, 0, n);
            }
            if (zip.getNextEntry() != null) throw new IOException("Unexpected HAP contents");
            binary = out.toByteArray();
        }
        int footer = binary.length - 32;
        byte[] bundle = BridgeContract.WATCH.getBytes(StandardCharsets.UTF_8);
        if (footer < 5 + bundle.length + 16 || binary[0] != (byte)0xbe) throw new IOException("Invalid watch package");
        ByteBuffer b = ByteBuffer.wrap(binary);
        if (b.getInt(1) != bundle.length || !Arrays.equals(bundle, Arrays.copyOfRange(binary, 5, 5 + bundle.length))
                || !Arrays.equals(MARKER, Arrays.copyOfRange(binary, footer, footer + MARKER.length)))
            throw new IOException("Not a signed Uspеvator Fit 3 package");
        int size = b.getInt(footer + 20);
        if (size < 48 || size > binary.length) throw new IOException("Invalid signature size");
        int start = binary.length - size;
        int profileAt = b.getInt(start + 4), cmsAt = b.getInt(start + 12);
        if (start < 5 + bundle.length || binary[start] != 2 || profileAt != start + 16
                || cmsAt <= profileAt || cmsAt >= footer) throw new IOException("Invalid signature layout");
        P7b profile = P7b.parse(Arrays.copyOfRange(binary, profileAt, cmsAt));
        if (!BridgeContract.WATCH.equals(profile.bundleName)) throw new IOException("Profile bundle differs");
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        Certificate leaf = factory.generateCertificate(new ByteArrayInputStream(P7b.fromPem(profile.leafCertPem)));
        if (leaf.getPublicKey() instanceof ECPublicKey) {
            ECPublicKey key = (ECPublicKey) leaf.getPublicKey();
            if (key.getParams().getCurve().getField().getFieldSize() == 256) {
                for (Certificate cert : factory.generateCertificates(new ByteArrayInputStream(binary, cmsAt, footer - cmsAt)))
                    if (cert.equals(leaf)) return key;
            }
        }
        throw new IOException("Profile certificate not present in the HAP signature");
    }
}
