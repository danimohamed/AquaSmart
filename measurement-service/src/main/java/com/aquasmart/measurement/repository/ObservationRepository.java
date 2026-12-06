package com.aquasmart.measurement.repository;

import com.aquasmart.measurement.domain.Observation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ObservationRepository extends JpaRepository<Observation, Long> {

    Page<Observation> findBySeriesIdOrderByObservedAtAsc(UUID seriesId, Pageable pageable);

    Page<Observation> findBySeriesIdAndObservedAtGreaterThanEqualAndObservedAtLessThanEqualOrderByObservedAtAsc(
            UUID seriesId, Instant from, Instant to, Pageable pageable);

    Page<Observation> findBySeriesIdAndObservedAtGreaterThanEqualOrderByObservedAtAsc(
            UUID seriesId, Instant from, Pageable pageable);

    Page<Observation> findBySeriesIdAndObservedAtLessThanEqualOrderByObservedAtAsc(
            UUID seriesId, Instant to, Pageable pageable);

    List<Observation> findBySeriesIdAndObservedAtGreaterThanEqualOrderByObservedAtAsc(
            UUID seriesId, Instant from);

    Optional<Observation> findFirstBySeriesIdOrderByObservedAtDesc(UUID seriesId);

    long countBySeriesId(UUID seriesId);

    void deleteBySeriesId(UUID seriesId);

    @Query("""
            select o from Observation o
            where o.series.id = :seriesId and o.observedAt > :after and o.observedAt <= :until
            order by o.observedAt asc
            """)
    List<Observation> findWindow(@Param("seriesId") UUID seriesId,
                                 @Param("after") Instant after,
                                 @Param("until") Instant until);

    @Modifying
    @Query("""
            update Observation o set o.value = :value
            where o.series.id = :seriesId and o.observedAt = :observedAt
            """)
    int updateValue(@Param("seriesId") UUID seriesId,
                    @Param("observedAt") Instant observedAt,
                    @Param("value") java.math.BigDecimal value);

    @Query("""
            select o from Observation o
            where o.series.id = :seriesId and o.observedAt >= :from
            order by o.observedAt asc
            """)
    List<Observation> findFrom(@Param("seriesId") UUID seriesId, @Param("from") Instant from);

    /*
     * Aggregate projection, positionally mapped onto ObservationAggregate:
     * count, first, last, min, max, average, sample standard deviation.
     * stddev_samp is understood by both PostgreSQL and H2.
     */
    @Query(value = """
            select count(o.id), min(o.observed_at), max(o.observed_at), min(o.value_num), max(o.value_num),
                   avg(o.value_num), stddev_samp(o.value_num)
            from measurement.observations o
            where o.series_id = :seriesId
              and (cast(:from as timestamp with time zone) is null or o.observed_at >= :from)
              and (cast(:to as timestamp with time zone) is null or o.observed_at <= :to)
            """, nativeQuery = true)
    Object[] rawAggregate(@Param("seriesId") UUID seriesId,
                          @Param("from") Instant from,
                          @Param("to") Instant to);

    /**
     * Runs {@link #rawAggregate} and converts the single result row.
     */
    default ObservationAggregate aggregate(UUID seriesId, Instant from, Instant to) {
        Object[] outer = rawAggregate(seriesId, from, to);
        if (outer == null || outer.length == 0 || outer[0] == null) {
            return ObservationAggregate.EMPTY;
        }
        Object[] row = (Object[]) outer[0];
        return new ObservationAggregate.Row(
                ((Number) row[0]).longValue(),
                toInstant(row[1]),
                toInstant(row[2]),
                row[3] == null ? null : ((Number) row[3]).doubleValue(),
                row[4] == null ? null : ((Number) row[4]).doubleValue(),
                row[5] == null ? null : ((Number) row[5]).doubleValue(),
                row[6] == null ? null : ((Number) row[6]).doubleValue());
    }

    /** Native drivers may return an {@code OffsetDateTime} for tz columns. */
    static Instant toInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof java.time.OffsetDateTime odt) {
            return odt.toInstant();
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toInstant();
        }
        return Instant.parse(value.toString());
    }

    @Query("""
            select o from Observation o
            where o.series.id = :seriesId and o.observedAt >= :from and o.observedAt <= :to
            order by o.observedAt asc
            """)
    List<Observation> findRange(@Param("seriesId") UUID seriesId,
                                @Param("from") Instant from,
                                @Param("to") Instant to);

    /**
     * The {@code limit} observations strictly before {@code before}, newest first.
     */
    @Query("""
            select o from Observation o
            where o.series.id = :seriesId and o.observedAt < :before
            order by o.observedAt desc
            """)
    List<Observation> findLastBefore(@Param("seriesId") UUID seriesId,
                                     @Param("before") Instant before,
                                     Pageable pageable);

    /**
     * The newest {@code limit} observations of the series (window of a forecast
     * whose end has not been pinned by the caller).
     */
    @Query("""
            select o from Observation o
            where o.series.id = :seriesId
            order by o.observedAt desc
            """)
    List<Observation> findLatest(@Param("seriesId") UUID seriesId, Pageable pageable);

    /**
     * Every value of one dataset between two instants, as
     * {@code [observationId, observedAt, variable, value]} in dataset order.
     * A dataset stores one series per variable, so this is what builds the
     * multivariate input vector of a single timestamp (see MeasurementService).
     */
    @Query("""
            select o.id, o.observedAt, o.series.variable, o.value
            from Observation o
            where o.series.dataset.id = :datasetId
              and o.observedAt >= :from and o.observedAt <= :to
            order by o.observedAt asc, o.series.variable asc
            """)
    List<Object[]> findFeatureValues(@Param("datasetId") UUID datasetId,
                                     @Param("from") Instant from,
                                     @Param("to") Instant to);
}
