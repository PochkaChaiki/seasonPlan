package com.seasonplan.workflows.adapter.in.web;

import java.math.BigDecimal;

record ReservationDecisionRequest(BigDecimal confirmedAmount, String comment) {}
