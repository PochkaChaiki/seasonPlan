package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.domain.MagicTaskStatus;
import java.util.List;
import java.util.UUID;

record TaskStatusGroupRequest(List<UUID> taskIds, MagicTaskStatus status) {}
