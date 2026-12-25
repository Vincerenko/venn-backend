package ca.venn.velocity;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VennApplication {
    public static void main(String[] args) {
        SpringApplication.run(VennApplication.class, args);
    }
}
