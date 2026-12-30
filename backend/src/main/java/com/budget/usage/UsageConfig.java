package com.budget.usage;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;

/** Every run writes usage lines. Only the deployed app's reach CloudWatch, so only those are ranked. */
@Configuration
public class UsageConfig implements WebMvcConfigurer {

    @Bean
    UsageRecorder usageRecorder() {
        return new UsageRecorder(Clock.systemUTC());
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new UsageInterceptor(usageRecorder())).addPathPatterns("/api/**");
    }
}
