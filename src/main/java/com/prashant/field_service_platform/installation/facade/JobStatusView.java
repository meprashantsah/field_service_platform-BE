package com.prashant.field_service_platform.installation.facade;

import java.util.UUID;

public record JobStatusView(UUID jobId, String jobNumber, String status) {}
