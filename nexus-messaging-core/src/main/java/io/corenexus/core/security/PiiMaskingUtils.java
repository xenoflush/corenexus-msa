package io.corenexus.core.security;

/**
 * Idempotent utility for masking PII before logging, storage, or event broadcasting.
 */
public final class PiiMaskingUtils {

  private PiiMaskingUtils() {}

  public static String maskPhone(String phoneNumber) {
    if (phoneNumber == null || phoneNumber.isBlank()) {
      return "";
    }
    String trimmed = phoneNumber.trim();
    if (trimmed.indexOf('*') >= 0) {
      return trimmed;
    }
    String digits = trimmed.replaceAll("[^0-9]", "");
    if (digits.length() == 11) {
      return digits.substring(0, 3) + "-****-" + digits.substring(7);
    }
    if (digits.length() == 10) {
      return digits.startsWith("02")
          ? "02-****-" + digits.substring(6)
          : digits.substring(0, 3) + "-***-" + digits.substring(6);
    }
    if (digits.length() == 9 && digits.startsWith("02")) {
      return "02-***-" + digits.substring(5);
    }
    if (digits.length() <= 4) {
      return "****";
    }
    int prefixLen = Math.min(2, digits.length() - 4);
    return digits.substring(0, prefixLen) + "****" + digits.substring(digits.length() - 4);
  }

  public static String maskIdentifier(String rawId) {
    if (rawId == null || rawId.isBlank()) {
      return "";
    }
    String trimmed = rawId.trim();
    if (trimmed.indexOf('*') >= 0) {
      return trimmed;
    }
    if (trimmed.length() <= 6) {
      return "*".repeat(trimmed.length());
    }
    int dashIndex = trimmed.indexOf('-');
    if (dashIndex > 0 && dashIndex + 1 < trimmed.length()) {
      return trimmed.substring(0, dashIndex + 2) + "******";
    }
    return trimmed.substring(0, 6) + "-*******";
  }

  public static String maskName(String name) {
    if (name == null || name.isBlank()) {
      return "";
    }
    String trimmed = name.trim();
    if (trimmed.length() == 1) {
      return "*";
    }
    if (trimmed.length() == 2) {
      return trimmed.charAt(0) + "*";
    }
    return trimmed.charAt(0) + "*".repeat(trimmed.length() - 2) + trimmed.charAt(trimmed.length() - 1);
  }

  public static String maskAddress(String address) {
    if (address == null || address.isBlank()) {
      return "";
    }
    String[] tokens = address.trim().split("\\s+");
    if (tokens.length <= 2) {
      return tokens[0] + " ***";
    }
    return tokens[0] + " " + tokens[1] + " ***";
  }
}
