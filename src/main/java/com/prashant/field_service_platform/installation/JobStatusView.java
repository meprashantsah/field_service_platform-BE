package com.prashant.field_service_platform.installation;

import java.util.UUID;

public record JobStatusView(UUID jobId, String jobNumber, String status) {}
