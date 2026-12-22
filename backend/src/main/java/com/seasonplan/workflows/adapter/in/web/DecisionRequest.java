package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.season.domain.ApprovalCondition;
import java.util.List;

record DecisionRequest(String comment, List<ApprovalCondition> conditions) {}
