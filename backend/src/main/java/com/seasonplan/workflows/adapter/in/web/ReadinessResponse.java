package com.seasonplan.workflows.adapter.in.web;

import java.util.List;
import java.util.Map;

record ReadinessResponse(boolean ready, Map<String, List<String>> errors) {}
