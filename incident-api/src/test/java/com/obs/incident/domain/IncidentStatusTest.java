package com.obs.incident.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IncidentStatusTest {

    @Test
    void enforcesDocumentedLifecycle() {
        assertThat(IncidentStatus.DETECTED.canTransitionTo(IncidentStatus.ACKNOWLEDGED)).isTrue();
        assertThat(IncidentStatus.DETECTED.canTransitionTo(IncidentStatus.RESOLVED)).isFalse();
        assertThat(IncidentStatus.ACKNOWLEDGED.canTransitionTo(IncidentStatus.INVESTIGATING)).isTrue();
        assertThat(IncidentStatus.INVESTIGATING.canTransitionTo(IncidentStatus.MITIGATED)).isTrue();
        assertThat(IncidentStatus.INVESTIGATING.canTransitionTo(IncidentStatus.RESOLVED)).isTrue();
        assertThat(IncidentStatus.MITIGATED.canTransitionTo(IncidentStatus.RESOLVED)).isTrue();
        assertThat(IncidentStatus.RESOLVED.allowedNext()).isEmpty();
    }

    @Test
    void parsesDbValuesAndRejectsUnknownStatus() {
        assertThat(IncidentStatus.fromDb("investigating")).isEqualTo(IncidentStatus.INVESTIGATING);
        assertThat(IncidentStatus.parse("Acknowledged")).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThatThrownBy(() -> IncidentStatus.parse("bogus"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
