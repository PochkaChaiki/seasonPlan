package com.seasonplan.work.application;

import com.seasonplan.work.adapter.out.persistence.JdbcParticipantQueries;
import com.seasonplan.shared.domain.DomainValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class ParticipantQueryValidationTest {
    @Test void invalidPaginationIsDomainValidationBeforeDatabaseAccess() {
        var jdbc = mock(JdbcTemplate.class);
        var queries = new JdbcParticipantQueries(jdbc);
        assertThatThrownBy(() -> queries.find(null, 101, 0)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> queries.find(null, 10, -1)).isInstanceOf(DomainValidationException.class);
        verifyNoInteractions(jdbc);
    }
}
