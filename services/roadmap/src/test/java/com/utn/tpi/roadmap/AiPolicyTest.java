package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.AiPolicy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The node rule of contract 01. */
class AiPolicyTest {

    @Test
    void aTutorNodeIsSocratic() {
        assertThat(AiPolicy.resolve(true, AiMode.TUTOR, null, true)).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void anAgentNodeFollowsItsLevel() {
        assertThat(AiPolicy.resolve(true, AiMode.AGENT, AgentLevel.ASSISTED, true)).isEqualTo(AiPolicy.ASSISTED);
        assertThat(AiPolicy.resolve(true, AiMode.AGENT, AgentLevel.AGENTIC, true)).isEqualTo(AiPolicy.AGENT);
    }

    @Test
    void aLegacyNodeWithoutModeIsSocratic() {
        assertThat(AiPolicy.resolve(true, null, null, true)).isEqualTo(AiPolicy.SOCRATIC_TUTOR);
    }

    @Test
    void anInheritingNodeResolvesNothingLocally() {
        assertThat(AiPolicy.resolve(null, null, null, true)).isNull();
        assertThat(AiPolicy.resolve(null, AiMode.AGENT, AgentLevel.AGENTIC, true)).isNull();
    }

    @Test
    void noPolicyWithoutPermissionOrWhenTheNodeTurnsTheAiOff() {
        assertThat(AiPolicy.resolve(null, null, null, false)).isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.resolve(true, AiMode.AGENT, AgentLevel.AGENTIC, false)).isEqualTo(AiPolicy.NONE);
        assertThat(AiPolicy.resolve(false, null, null, true)).isEqualTo(AiPolicy.NONE);
    }
}
