package com.seasonplan.work.application.port;
import com.seasonplan.work.api.ParticipantFacts;
import java.util.UUID;
import java.time.Instant;
public interface ParticipantProvisionRepository { void insert(ParticipantFacts facts, UUID accountId, String actorId, Instant time, String policyVersion); }
