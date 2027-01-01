package io.camelbee.quarkus.example.config;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;

/**
 * The connection that the spring-rabbitmq component uses. Quarkus does not create one by itself.
 */
@ApplicationScoped
public class RabbitmqConfig {

  /**
   * Connects to the configured broker.
   *
   * @param hostname the host of the broker.
   * @param port     its AMQP port.
   * @param username the user.
   * @param password the password.
   * @return the connection factory.
   */
  @Produces
  @ApplicationScoped
  ConnectionFactory connectionFactory(
      @ConfigProperty(name = "rabbitmq.hostname") String hostname,
      @ConfigProperty(name = "rabbitmq.port") int port,
      @ConfigProperty(name = "rabbitmq.username") String username,
      @ConfigProperty(name = "rabbitmq.password") String password) {
    final CachingConnectionFactory factory = new CachingConnectionFactory(hostname, port);
    factory.setUsername(username);
    factory.setPassword(password);
    return factory;
  }
}
