package com.aquasmart.activity;

import org.springframework.amqp.core.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration
@ConditionalOnProperty(name="aquasmart.events.enabled", havingValue="true")
class ForecastEvents {
    @Bean
    Declarables forecastTopology() {
        var exchange = new FanoutExchange("aquasmart.forecasts");
        var alerts = new Queue("aquasmart.alerts", true);
        var activity = new Queue("aquasmart.activity", true);
        return new Declarables(exchange, alerts, activity,
                BindingBuilder.bind(alerts).to(exchange),
                BindingBuilder.bind(activity).to(exchange));
    }
}
