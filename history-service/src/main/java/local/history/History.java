package local.history;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

@SpringBootApplication
@EnableScheduling
public class History {
    public static void main(String[] args) {
        SpringApplication.run(History.class,args);
    }

    @Bean
    DefaultErrorHandler retryTransientErrors() {
        return new DefaultErrorHandler(new FixedBackOff(3000,FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
