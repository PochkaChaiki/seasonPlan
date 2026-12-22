package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.adapter.out.persistence.JdbcParticipantQueries;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ParticipantQueryValidationTest {
  @Test
  void invalidPaginationIsDomainValidationBeforeDatabaseAccess() {
    var jdbc = mock(JdbcTemplate.class);
    var queries = new JdbcParticipantQueries(jdbc);
    assertThatThrownBy(() -> queries.find(null, 101, 0))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> queries.find(null, 10, -1))
        .isInstanceOf(DomainValidationException.class);
    verifyNoInteractions(jdbc);
  }
}
