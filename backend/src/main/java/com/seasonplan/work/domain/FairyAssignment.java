package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.ExecutionTime;

import java.util.UUID;

public class FairyAssignment {
    private UUID id;
    private UUID magicTaskId;
    private String fairyId;
    private String role;
    private String talent;
    private AssignmentStatus status;
    private java.time.Instant confirmedAt;

    public FairyAssignment() {
    }

    public FairyAssignment(UUID id, UUID magicTaskId, String fairyId, String role, String talent, AssignmentStatus status) {
        this(id, magicTaskId, fairyId, role, talent, status, null);
    }

    public FairyAssignment(UUID id, UUID magicTaskId, String fairyId, String role, String talent, AssignmentStatus status, java.time.Instant confirmedAt) {
        this.confirmedAt = ExecutionTime.canonical(confirmedAt);
        this.id = id;
        this.magicTaskId = magicTaskId;
        this.fairyId = fairyId;
        this.role = role;
        this.talent = talent;
        this.status = status;
    }

    public UUID id() {
        return id;
    }

    public UUID magicTaskId() {
        return magicTaskId;
    }

    public String fairyId() {
        return fairyId;
    }

    public String role() {
        return role;
    }

    public String talent() {
        return talent;
    }

    public java.time.Instant confirmedAt() { return confirmedAt; }

    public AssignmentStatus status() {
        return status;
    }

    public void supersede() {
        if (status == AssignmentStatus.SUPERSEDED) throw new IllegalStateException("assignment is already superseded");
        status = AssignmentStatus.SUPERSEDED;
    }

    public void confirm(java.time.Instant time) {
        if (status != AssignmentStatus.PROPOSED || time == null) {
            throw new IllegalStateException("only a proposed assignment can be confirmed with a time");
        }
        status = AssignmentStatus.CONFIRMED;
        confirmedAt = ExecutionTime.canonical(time);
    }
}
