package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.domain.AssignmentStatus;

record AssignmentRequest(String fairyId, String role, String talent, AssignmentStatus status) {}
