package com.seasonplan.workflows.adapter.in.web;

import java.math.BigDecimal;
import java.util.UUID;

record ReservationRequest(BigDecimal requestedAmount, UUID requestId) {}
