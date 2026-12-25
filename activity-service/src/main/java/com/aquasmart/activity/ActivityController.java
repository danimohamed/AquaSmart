package com.aquasmart.activity;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.*;

@RestController
@ConditionalOnProperty(name="aquasmart.events.enabled", havingValue="true")
public class ActivityController {
    private final JdbcTemplate db;

    public ActivityController(JdbcTemplate db) { this.db = db; }

    @RabbitListener(queues="aquasmart.activity")
    public void recordEvent(String id) {
        db.update("insert into activity.forecast_events(prediction_id) values (?) on conflict do nothing",
                UUID.fromString(id));
    }

    record Event(UUID predictionId, Instant receivedAt) {}

    @GetMapping("/api/activity")
    public List<Event> recent() {
        return db.query("select prediction_id, received_at from activity.forecast_events order by received_at desc limit 50",
                (row, i) -> new Event(row.getObject(1, UUID.class), row.getTimestamp(2).toInstant()));
    }
}
