package com.donatrack.incentivos.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMqIncentivosConfig {

    @Value("${donatrack.rabbitmq.exchange:donatrack.events.exchange}")
    private String exchangeName;

    @Value("${donatrack.rabbitmq.queues.incentivos-donaciones:q.incentivos.donaciones}")
    private String qIncentivosDonaciones;

    @Value("${donatrack.rabbitmq.queues.incentivos-entregas:q.incentivos.entregas}")
    private String qIncentivosEntregas;

    @Value("${donatrack.rabbitmq.queues.incentivos-donaciones-registradas:q.incentivos.donaciones-registradas}")
    private String qIncentivosDonacionesRegistradas;

    @Bean
    public MessageConverter jsonMessageConverter(com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        objectMapper.findAndRegisterModules();
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        return template;
    }

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(exchangeName, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange("donatrack.dlx", true, false);
    }

    @Bean
    public Queue incentivosDlq() {
        return QueueBuilder.durable("dlq.incentivos").build();
    }

    @Bean
    public Binding bindIncentivosDlq(Queue incentivosDlq, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(incentivosDlq).to(deadLetterExchange).with("dlq.incentivos");
    }

    @Bean
    public Queue incentivosDonacionesQueue() {
        return QueueBuilder.durable(qIncentivosDonaciones)
                .withArgument("x-dead-letter-exchange", "donatrack.dlx")
                .withArgument("x-dead-letter-routing-key", "dlq.incentivos")
                .build();
    }

    @Bean
    public Queue incentivosEntregasQueue() {
        return QueueBuilder.durable(qIncentivosEntregas)
                .withArgument("x-dead-letter-exchange", "donatrack.dlx")
                .withArgument("x-dead-letter-routing-key", "dlq.incentivos")
                .build();
    }

    @Bean
    public Queue incentivosDonacionesRegistradasQueue() {
        return QueueBuilder.durable(qIncentivosDonacionesRegistradas)
                .withArgument("x-dead-letter-exchange", "donatrack.dlx")
                .withArgument("x-dead-letter-routing-key", "dlq.incentivos")
                .build();
    }

    @Bean
    public Binding bindIncentivosDonaciones(Queue incentivosDonacionesQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(incentivosDonacionesQueue).to(eventsExchange).with("donacion.asignada");
    }

    @Bean
    public Binding bindIncentivosDonacionesRegistradas(Queue incentivosDonacionesRegistradasQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(incentivosDonacionesRegistradasQueue).to(eventsExchange).with("donacion.registrada");
    }

    @Bean
    public Binding bindIncentivosEntregas(Queue incentivosEntregasQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(incentivosEntregasQueue).to(eventsExchange).with("entrega.confirmada");
    }
}
