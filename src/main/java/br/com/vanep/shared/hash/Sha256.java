package br.com.vanep.shared.hash;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class Sha256 {

  private Sha256() {}

  public static byte[] digestOf(byte[] content) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(content);
    } catch (NoSuchAlgorithmException missing) {
      throw new IllegalStateException("Every Java platform ships SHA-256", missing);
    }
  }

  public static String hexOf(byte[] content) {
    return HexFormat.of().formatHex(digestOf(content));
  }
}
