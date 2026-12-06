package com.aquasmart.forecast.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One forecast value: the step index, the forecast instant and the predicted
 * value in the target's physical unit, plus the measured value when it has
 * become available (filled by the comparison endpoint).
 */
@Entity
@Table(name = "prediction_values",
        indexes = {
                @Index(name = "idx_prediction_values_forecast_at", columnList = "forecast_at")
        })
public class PredictionValue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "prediction_id", nullable = false)
    private Prediction prediction;

    @Column(nullable = false)
    private int step;

    @Column(name = "forecast_at", nullable = false)
    private Instant forecastAt;

    @Column(name = "value_num", nullable = false, precision = 18, scale = 6)
    private BigDecimal value;

    @Column(name = "actual_value", precision = 18, scale = 6)
    private BigDecimal actualValue;

    protected PredictionValue() {
    }

    public PredictionValue(int step, Instant forecastAt, BigDecimal value) {
        this.step = step;
        this.forecastAt = forecastAt;
        this.value = value;
    }

    void attach(Prediction prediction) {
        this.prediction = prediction;
    }

    public void recordActual(BigDecimal actual) {
        this.actualValue = actual;
    }

    public Long getId() {
        return id;
    }

    public Prediction getPrediction() {
        return prediction;
    }

    public int getStep() {
        return step;
    }

    public Instant getForecastAt() {
        return forecastAt;
    }

    public BigDecimal getValue() {
        return value;
    }

    public BigDecimal getActualValue() {
        return actualValue;
    }
}
