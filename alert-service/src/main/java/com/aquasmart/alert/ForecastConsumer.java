package com.aquasmart.alert;

import com.aquasmart.alert.service.EvaluationOrchestrator;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.UUID;

@Component
@ConditionalOnProperty(name="aquasmart.events.enabled", havingValue="true")
record ForecastConsumer(EvaluationOrchestrator orchestrator) {
    @RabbitListener(queues="aquasmart.alerts")
    public void evaluate(String id) {
        orchestrator.evaluatePrediction(UUID.fromString(id));
    }
}
