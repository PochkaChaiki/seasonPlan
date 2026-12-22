package com.seasonplan.identity.adapter.out.spring;

import com.seasonplan.identity.api.UserReferenceQueries;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Session roles do not grant access after the underlying account is disabled. */
public final class ActiveSessionFilter extends OncePerRequestFilter {
  private final UserReferenceQueries users;

  /** Creates an active session filter with the supplied users. */
  public ActiveSessionFilter(UserReferenceQueries users) {
    this.users = users;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return "GET".equals(request.getMethod()) && "/auth/csrf".equals(request.getServletPath());
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication != null
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof LocalUserDetails user
        && users.findActiveUser(user.userId()).isEmpty()) {
      throw new AccessDeniedException("active account required");
    }
    chain.doFilter(request, response);
  }
}
