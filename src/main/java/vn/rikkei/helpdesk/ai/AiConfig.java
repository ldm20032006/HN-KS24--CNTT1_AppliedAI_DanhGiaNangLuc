package vn.rikkei.helpdesk.ai;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    @Bean
    public Clock triageClock() {
        return Clock.systemUTC();
    }
}
