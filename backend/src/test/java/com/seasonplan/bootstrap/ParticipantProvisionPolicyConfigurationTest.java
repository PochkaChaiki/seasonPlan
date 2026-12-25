package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.WorkPolicyUnavailableException;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class ParticipantProvisionPolicyConfigurationTest {
  @Test
  void onlyDevAndTestWithoutProductionPermitCoordinatorRegistration() {
    var coordinator =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    var administrator = new CurrentActor(UUID.randomUUID(), "administrator", Set.of(), true);
    for (String profile : new String[] {"dev", "test"}) {
      var policy = policyFor(profile);
      assertThatCode(() -> policy.require(coordinator)).doesNotThrowAnyException();
      assertThatThrownBy(() -> policy.require(administrator))
          .isInstanceOf(AccessDeniedForRoleException.class);
    }
    for (String[] profiles :
        new String[][] {{}, {"prod"}, {"production"}, {"dev", "prod"}, {"test", "production"}}) {
      assertThatThrownBy(() -> policyFor(profiles).require(coordinator))
          .isInstanceOf(WorkPolicyUnavailableException.class);
    }
  }

  @Test
  void onlyDevAndTestWithoutProductionPermitOwnTalentEdits() {
    var participant =
        new CurrentActor(
            UUID.randomUUID(),
            "participant",
            Set.of(ActorRole.FAIRY_PARTICIPANT, ActorRole.FAIRY_PLANNER));
    var coordinator =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    for (String profile : new String[] {"dev", "test"}) {
      var policy = policyFor(profile);
      assertThatCode(() -> policy.requireSelfTalentEdit(participant)).doesNotThrowAnyException();
      assertThatThrownBy(() -> policy.requireSelfTalentEdit(coordinator))
          .isInstanceOf(AccessDeniedForRoleException.class);
    }
    for (String[] profiles :
        new String[][] {{}, {"prod"}, {"production"}, {"dev", "prod"}, {"test", "production"}}) {
      assertThatThrownBy(() -> policyFor(profiles).requireSelfTalentEdit(participant))
          .isInstanceOf(WorkPolicyUnavailableException.class);
    }
  }

  private ParticipantProvisionPolicy policyFor(String... profiles) {
    try (var context = new AnnotationConfigApplicationContext()) {
      context.getEnvironment().setActiveProfiles(profiles);
      context.getBeanFactory().registerSingleton("lifecycle", new LifecycleConfiguration());
      var bean = new RootBeanDefinition();
      bean.setFactoryBeanName("lifecycle");
      bean.setFactoryMethodName("participantProvisionPolicy");
      bean.setAutowireMode(AutowireCapableBeanFactory.AUTOWIRE_CONSTRUCTOR);
      context.registerBeanDefinition("participantProvisionPolicy", bean);
      context.refresh();
      return context.getBean(ParticipantProvisionPolicy.class);
    }
  }
}
