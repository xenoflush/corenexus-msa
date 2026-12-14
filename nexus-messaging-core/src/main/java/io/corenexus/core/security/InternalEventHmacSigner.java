package io.corenexus.core.security;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Computes and verifies HMAC-SHA256 signatures with replay-window protection for internal event bus calls.
 */
@Component
public class InternalEventHmacSigner {

  public static final String HEADER_TIMESTAMP = "X-Nexus-Timestamp";
  public static final String HEADER_EVENT_ID = "X-Nexus-Event-Id";
  public static final String HEADER_TOPIC = "X-Nexus-Topic";
  public static final String HEADER_SIGNATURE = "X-Nexus-Signature";

  private static final String HMAC_ALG = "HmacSHA256";

  private final NexusSecurityProperties properties;

  public InternalEventHmacSigner(NexusSecurityProperties properties) {
    this.properties = properties;
  }

  public String sign(long epochSeconds, String eventId, String topicName, byte[] bodyBytes) {
    String bodyHash = sha256Hex(bodyBytes == null ? new byte[0] : bodyBytes);
    String canonical = epochSeconds + "." + safe(eventId) + "." + safe(topicName) + "." + bodyHash;
    try {
      Mac mac = Mac.getInstance(HMAC_ALG);
      mac.init(new SecretKeySpec(
          properties.getInternalHmacSecret().getBytes(StandardCharsets.UTF_8), HMAC_ALG));
      byte[] rawHmac = mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
      return Base64.getEncoder().encodeToString(rawHmac);
    } catch (NoSuchAlgorithmException | InvalidKeyException ex) {
      throw new IllegalStateException("HMAC 서명 생성 실패", ex);
    }
  }

  public boolean verify(
      String timestampHeader,
      String eventId,
      String topicName,
      String signatureHeader,
      byte[] bodyBytes
  ) {
    if (isBlank(timestampHeader) || isBlank(eventId) || isBlank(topicName) || isBlank(signatureHeader)) {
      return false;
    }
    long timestampSec;
    try {
      timestampSec = Long.parseLong(timestampHeader.trim());
    } catch (NumberFormatException ex) {
      return false;
    }
    long nowSec = Instant.now().getEpochSecond();
    if (Math.abs(nowSec - timestampSec) > properties.getHmacMaxSkewSeconds()) {
      return false;
    }
    String expected = sign(timestampSec, eventId.trim(), topicName.trim(), bodyBytes);
    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8),
        signatureHeader.trim().getBytes(StandardCharsets.UTF_8));
  }

  private String sha256Hex(byte[] input) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(input));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 초기화 실패", ex);
    }
  }

  private String safe(String value) {
    return value == null ? "" : value.trim();
  }

  private boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
