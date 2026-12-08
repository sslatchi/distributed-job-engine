package com.sailatchi.jobengine.handlers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sailatchi.jobengine.core.NonRetryableJobException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Three example job types. Any bean implementing JobHandler is picked up automatically. */
@Configuration
public class DemoHandlers {

    @Bean
    SimulatedWorkHandler sendEmailHandler(ObjectMapper json) {
        return new SimulatedWorkHandler(json) {
            @Override
            public String type() {
                return "email.send";
            }

            @Override
            protected void validate(JsonNode p) throws NonRetryableJobException {
                if (!p.path("to").asText("").contains("@")) {
                    throw new NonRetryableJobException("payload.to must be an email address");
                }
            }

            @Override
            protected String describeResult(JsonNode p) {
                return "Sent to " + p.path("to").asText();
            }
        };
    }

    @Bean
    SimulatedWorkHandler resizeImageHandler(ObjectMapper json) {
        return new SimulatedWorkHandler(json) {
            @Override
            public String type() {
                return "image.resize";
            }

            @Override
            protected String describeResult(JsonNode p) {
                return "Resized to " + p.path("width").asInt(800) + "px";
            }
        };
    }

    @Bean
    SimulatedWorkHandler buildReportHandler(ObjectMapper json) {
        return new SimulatedWorkHandler(json) {
            @Override
            public String type() {
                return "report.build";
            }

            @Override
            protected String describeResult(JsonNode p) {
                return "Built report " + p.path("name").asText("untitled");
            }
        };
    }
}
