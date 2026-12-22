package com.seasonplan.identity.adapter.out.spring;

import com.seasonplan.identity.application.port.PasswordHasher;
import org.springframework.security.crypto.password.PasswordEncoder;

/** Model for spring password hasher. */
public class SpringPasswordHasher implements PasswordHasher {
  private final PasswordEncoder encoder;

  /** Creates a spring password hasher with the supplied encoder. */
  public SpringPasswordHasher(PasswordEncoder encoder) {
    this.encoder = encoder;
  }

  @Override
  public String encode(String password) {
    return encoder.encode(password);
  }

  @Override
  public boolean matches(String password, String encodedHash) {
    return encoder.matches(password, encodedHash);
  }
}
