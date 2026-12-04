package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;

import com.prashant.field_service_platform.support.AbstractPostgresIntegrationTest;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/**
 * The hot installation queries use their indexes on a table of realistic size (30,000 jobs). Rows
 * are inserted with foreign keys switched off and rolled back afterwards, so other tests never see
 * them.
 */
@Transactional
class QueryPlanTest extends AbstractPostgresIntegrationTest {

  /** Branch ids and the engineer's id are derived the same way the seed derives them. */
  private static final String BRANCHES = "md5('branch' || 3)::uuid, md5('branch' || 4)::uuid";

  private static final String ENGINEER = "md5('eng' || 5)::uuid";
  private static final String SINCE = "now() - interval '1 day'";

  @BeforeEach
  void seedThirtyThousandJobs() {
    jdbc.sql("SET LOCAL session_replication_role = replica").update();
    jdbc.sql(
            """
            INSERT INTO installation_job (service_id, customer_id, branch_id, address_snapshot,
                status, assigned_engineer_id, scheduled_start, scheduled_end, completed_at,
                created_at, updated_at)
            SELECT gen_random_uuid(), gen_random_uuid(), md5('branch' || (g % 17))::uuid, '{}'::jsonb,
                   s.status,
                   CASE WHEN s.status = 'SCHEDULED' THEN NULL ELSE md5('eng' || (g % 401))::uuid END,
                   now() + (g || ' minutes')::interval,
                   now() + (g || ' minutes')::interval + interval '2 hours',
                   CASE WHEN s.status = 'COMPLETED' THEN now() END,
                   now() - (g || ' minutes')::interval,
                   now() - ((g * 7 % 9000) || ' minutes')::interval
            FROM generate_series(1, 30000) g,
                 LATERAL (SELECT (ARRAY['SCHEDULED','ASSIGNED','IN_PROGRESS','COMPLETED','CANCELLED'])
                                 [1 + (g / 17) % 5] AS status) s
            """)
        .update();
    jdbc.sql(
            """
            INSERT INTO installation_job_assignment (job_id, branch_id, engineer_id, assigned_by,
                assigned_at, unassigned_at)
            SELECT gen_random_uuid(), md5('branch' || (g % 17))::uuid, md5('eng' || (g % 401))::uuid,
                   md5('eng' || 0)::uuid, now() - interval '30 days',
                   CASE WHEN g % 10 = 0 THEN now() - ((g % 5000) || ' minutes')::interval END
            FROM generate_series(1, 30000) g
            """)
        .update();
    jdbc.sql(
            """
            INSERT INTO installation_completion_submission (job_id, branch_id, engineer_id, sync_id,
                base_version, request_hash, status, conflict_reason, completed_at_client, received_at)
            SELECT gen_random_uuid(), md5('branch' || (g % 17))::uuid, md5('eng' || (g % 401))::uuid,
                   gen_random_uuid(), 0, md5(g::text),
                   CASE WHEN g % 100 = 0 THEN 'NEEDS_REVIEW' ELSE 'APPLIED' END,
                   CASE WHEN g % 100 = 0 THEN 'JOB_CHANGED' END,
                   now(), now() - (g || ' minutes')::interval
            FROM generate_series(1, 10000) g
            """)
        .update();
    jdbc.sql(
            "ANALYZE installation_job, installation_job_assignment,"
                + " installation_completion_submission")
        .update();
  }

  @Test
  void officeJobListUsesTheBranchStatusIndex() {
    String plan =
        plan(
            "SELECT * FROM installation_job WHERE branch_id IN ("
                + BRANCHES
                + ") AND status = 'SCHEDULED' ORDER BY scheduled_start LIMIT 20");

    assertThat(plan).contains("ix_job_branch_status_start").doesNotContain("Seq Scan");
  }

  @Test
  void engineerFirstPullUsesTheAssigneeIndex() {
    String plan =
        plan(
            "SELECT * FROM installation_job WHERE assigned_engineer_id = "
                + ENGINEER
                + " AND branch_id IN ("
                + BRANCHES
                + ") AND status IN ('ASSIGNED', 'IN_PROGRESS')");

    assertThat(plan).contains("ix_job_assignee_updated").doesNotContain("Seq Scan");
  }

  @Test
  void engineerIncrementalPullIsTwoIndexLookups() {
    // Same shape as JobAssignmentRepository.findJobIdsUnassignedSince, then findChangedFor.
    String takenAway =
        "SELECT a.job_id FROM installation_job_assignment a WHERE a.engineer_id = "
            + ENGINEER
            + " AND a.unassigned_at > "
            + SINCE;
    assertThat(plan(takenAway))
        .contains("ix_assignment_engineer_unassigned")
        .doesNotContain("Seq Scan");

    String ids =
        jdbc.sql(takenAway).query(UUID.class).list().stream()
            .map(id -> "'" + id + "'::uuid")
            .collect(Collectors.joining(", ", "", ""));
    String changed =
        plan(
            "SELECT * FROM installation_job j WHERE (j.assigned_engineer_id = "
                + ENGINEER
                + " AND j.branch_id IN ("
                + BRANCHES
                + ") AND j.updated_at > "
                + SINCE
                + ") OR (j.id IN ("
                + (ids.isEmpty() ? "NULL" : ids)
                + ") AND (j.assigned_engineer_id IS NULL OR j.assigned_engineer_id <> "
                + ENGINEER
                + "))");

    assertThat(changed).doesNotContain("Seq Scan");
  }

  @Test
  void reviewQueueUsesThePartialIndex() {
    String plan =
        plan(
            "SELECT * FROM installation_completion_submission WHERE branch_id IN ("
                + BRANCHES
                + ") AND status = 'NEEDS_REVIEW' ORDER BY received_at LIMIT 20");

    assertThat(plan).contains("ix_submission_review_queue").doesNotContain("Seq Scan");
  }

  private String plan(String sql) {
    return String.join("\n", jdbc.sql("EXPLAIN (ANALYZE) " + sql).query(String.class).list());
  }
}
