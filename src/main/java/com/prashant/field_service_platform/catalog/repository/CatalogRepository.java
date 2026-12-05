package com.prashant.field_service_platform.catalog.repository;

import com.prashant.field_service_platform.catalog.domain.PlanTerms;
import com.prashant.field_service_platform.catalog.facade.PlanVersionView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Plain SQL: read joins and writes on the jsonb benefits column (see CLAUDE.md section 6). */
@Repository
@RequiredArgsConstructor
public class CatalogRepository {

  private static final String SELECT =
      """
      SELECT p.id AS plan_id, p.code, p.name, v.id AS version_id, v.version_number, v.status,
             v.price_amount, v.currency, v.billing_period, v.contract_months,
             v.installation_required, v.payment_required, v.benefits::text AS benefits
      FROM catalog_plan_version v JOIN catalog_plan p ON p.id = v.plan_id
      """;

  private static final RowMapper<PlanVersionView> MAPPER =
      (rs, row) ->
          new PlanVersionView(
              rs.getObject("plan_id", UUID.class),
              rs.getString("code"),
              rs.getString("name"),
              rs.getObject("version_id", UUID.class),
              rs.getInt("version_number"),
              rs.getString("status"),
              rs.getBigDecimal("price_amount"),
              rs.getString("currency"),
              rs.getString("billing_period"),
              rs.getInt("contract_months"),
              rs.getBoolean("installation_required"),
              rs.getBoolean("payment_required"),
              rs.getString("benefits"));

  private final JdbcClient jdbc;

  public List<PlanVersionView> findCurrent() {
    return jdbc.sql(
            SELECT
                + """
                WHERE p.status = 'ACTIVE' AND v.status = 'PUBLISHED'
                  AND v.version_number = (SELECT max(x.version_number) FROM catalog_plan_version x
                                          WHERE x.plan_id = p.id AND x.status = 'PUBLISHED')
                ORDER BY p.name
                """)
        .query(MAPPER)
        .list();
  }

  public Optional<PlanVersionView> find(UUID planId, int versionNumber) {
    return jdbc.sql(SELECT + " WHERE p.id = :plan AND v.version_number = :number")
        .param("plan", planId)
        .param("number", versionNumber)
        .query(MAPPER)
        .optional();
  }

  public List<PlanVersionView> findAllById(Collection<UUID> versionIds) {
    return jdbc.sql(SELECT + " WHERE v.id IN (:ids)").param("ids", versionIds).query(MAPPER).list();
  }

  // ---------------------------------------------------------------- plan management

  /** A plan row, without its versions. */
  public record PlanRow(
      UUID id, String code, String name, @Nullable String description, String status) {}

  /** One version row of a plan. */
  public record VersionRow(
      UUID planId,
      int versionNumber,
      String status,
      BigDecimal price,
      String currency,
      String billingPeriod,
      int contractMonths,
      boolean installationRequired,
      boolean paymentRequired,
      String benefits,
      @Nullable LocalDate effectiveFrom,
      @Nullable Instant publishedAt) {}

  private static final RowMapper<PlanRow> PLAN_ROW =
      (rs, row) ->
          new PlanRow(
              rs.getObject("id", UUID.class),
              rs.getString("code"),
              rs.getString("name"),
              rs.getString("description"),
              rs.getString("status"));

  private static final RowMapper<VersionRow> VERSION_ROW =
      (rs, row) ->
          new VersionRow(
              rs.getObject("plan_id", UUID.class),
              rs.getInt("version_number"),
              rs.getString("status"),
              rs.getBigDecimal("price_amount"),
              rs.getString("currency"),
              rs.getString("billing_period"),
              rs.getInt("contract_months"),
              rs.getBoolean("installation_required"),
              rs.getBoolean("payment_required"),
              rs.getString("benefits"),
              rs.getObject("effective_from", LocalDate.class),
              rs.getObject("published_at", OffsetDateTime.class) == null
                  ? null
                  : rs.getObject("published_at", OffsetDateTime.class).toInstant());

  /**
   * @throws org.springframework.dao.DuplicateKeyException if the code is taken
   */
  public UUID insertPlan(String code, String name, @Nullable String description) {
    return jdbc.sql(
            "INSERT INTO catalog_plan (code, name, description) VALUES (:code, :name, :description)"
                + " RETURNING id")
        .param("code", code)
        .param("name", name)
        .param("description", description)
        .query((rs, row) -> rs.getObject(1, UUID.class))
        .single();
  }

  public Optional<PlanRow> findPlan(UUID planId) {
    return jdbc.sql("SELECT id, code, name, description, status FROM catalog_plan WHERE id = :id")
        .param("id", planId)
        .query(PLAN_ROW)
        .optional();
  }

  public List<PlanRow> findPlans(int limit, long offset) {
    return jdbc.sql(
            "SELECT id, code, name, description, status FROM catalog_plan"
                + " ORDER BY name, id LIMIT :limit OFFSET :offset")
        .param("limit", limit)
        .param("offset", offset)
        .query(PLAN_ROW)
        .list();
  }

  public long countPlans() {
    return jdbc.sql("SELECT count(*) FROM catalog_plan").query(Long.class).single();
  }

  /** Versions of the given plans, newest first. */
  public List<VersionRow> findVersions(Collection<UUID> planIds) {
    return jdbc.sql(
            """
            SELECT plan_id, version_number, status, price_amount, currency, billing_period,
                   contract_months, installation_required, payment_required,
                   benefits::text AS benefits, effective_from, published_at
            FROM catalog_plan_version WHERE plan_id IN (:ids)
            ORDER BY plan_id, version_number DESC
            """)
        .param("ids", planIds)
        .query(VERSION_ROW)
        .list();
  }

  /** Overwrites the plan's draft; false when it has none. */
  public boolean updateDraft(UUID planId, PlanTerms terms, UUID by) {
    return jdbc.sql(
                """
                UPDATE catalog_plan_version
                SET price_amount = :price, currency = :currency, billing_period = :period,
                    contract_months = :months, installation_required = :installation,
                    payment_required = :payment, benefits = CAST(:benefits AS jsonb),
                    created_by = :by
                WHERE plan_id = :plan AND status = 'DRAFT'
                """)
            .params(termsParams(planId, terms, by))
            .update()
        > 0;
  }

  /** Adds the next version number as a draft. */
  public void insertDraft(UUID planId, PlanTerms terms, UUID by) {
    jdbc.sql(
            """
            INSERT INTO catalog_plan_version
              (plan_id, version_number, status, price_amount, currency, billing_period,
               contract_months, installation_required, payment_required, benefits, created_by)
            VALUES
              (:plan,
               (SELECT coalesce(max(version_number), 0) + 1 FROM catalog_plan_version
                WHERE plan_id = :plan),
               'DRAFT', :price, :currency, :period, :months, :installation, :payment,
               CAST(:benefits AS jsonb), :by)
            """)
        .params(termsParams(planId, terms, by))
        .update();
  }

  /** Freezes the draft; false when there is none. The database trigger keeps it frozen. */
  public boolean publishDraft(UUID planId, LocalDate effectiveFrom, Instant at) {
    return jdbc.sql(
                """
                UPDATE catalog_plan_version
                SET status = 'PUBLISHED', effective_from = :from, published_at = :at
                WHERE plan_id = :plan AND status = 'DRAFT'
                """)
            .param("plan", planId)
            .param("from", effectiveFrom)
            .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
            .update()
        > 0;
  }

  /** Bumps the plan's version and timestamp after any change to it or its versions. */
  public void touch(UUID planId, Instant at) {
    jdbc.sql("UPDATE catalog_plan SET updated_at = :at, version = version + 1 WHERE id = :id")
        .param("id", planId)
        .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
        .update();
  }

  private static Map<String, Object> termsParams(UUID planId, PlanTerms terms, UUID by) {
    return Map.of(
        "plan", planId,
        "price", terms.price(),
        "currency", terms.currency(),
        "period", terms.billingPeriod(),
        "months", terms.contractMonths(),
        "installation", terms.installationRequired(),
        "payment", terms.paymentRequired(),
        "benefits", terms.benefitsJson(),
        "by", by);
  }
}
