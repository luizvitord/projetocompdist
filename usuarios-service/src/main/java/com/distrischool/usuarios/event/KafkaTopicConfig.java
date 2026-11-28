package com.distrischool.usuarios.event;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {

    @Bean
    NewTopic passwordResetRequestedTopic() {
        return TopicBuilder.name(KafkaTopics.PASSWORD_RESET_REQUESTED).partitions(3).replicas(1).build();
    }
}
