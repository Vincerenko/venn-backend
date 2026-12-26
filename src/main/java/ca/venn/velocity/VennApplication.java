package ca.venn.velocity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VennApplication {
    public static void main(String[] args) {
        SpringApplication.run(VennApplication.class, args);
    }

    /** A bean, so that tests can fix what "now" is. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
