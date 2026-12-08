package com.lootfast.backend.staff.service;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/**
 * Sinh mật khẩu tạm 16 ký tự bằng {@link SecureRandom}, luôn có chữ hoa, chữ thường và chữ số.
 * Bỏ các ký tự dễ nhầm (0/O, 1/l/I) vì nhân viên phải gõ lại từ email.
 */
@Component
public class TemporaryPasswordGenerator {
  static final int LENGTH = 16;
  private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
  private static final String DIGITS = "23456789";
  private static final String ALL = UPPER + LOWER + DIGITS;

  private final SecureRandom random = new SecureRandom();

  public String generate() {
    char[] password = new char[LENGTH];
    password[0] = pick(UPPER);
    password[1] = pick(LOWER);
    password[2] = pick(DIGITS);
    for (int i = 3; i < LENGTH; i++) {
      password[i] = pick(ALL);
    }
    // Trộn để ba ký tự bắt buộc không luôn nằm ở đầu.
    for (int i = LENGTH - 1; i > 0; i--) {
      int j = random.nextInt(i + 1);
      char tmp = password[i];
      password[i] = password[j];
      password[j] = tmp;
    }
    return new String(password);
  }

  private char pick(String alphabet) {
    return alphabet.charAt(random.nextInt(alphabet.length()));
  }
}
