package com.budget.usage;

import com.budget.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;

/** Only the deployed app records: local mode means a run on someone's own computer. */
@Configuration
@RequiredArgsConstructor
public class UsageConfig implements WebMvcConfigurer {

    private final AuthProperties authProperties;

    @Bean
    UsageRecorder usageRecorder() {
        return new UsageRecorder(Clock.systemUTC());
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!authProperties.isLocalMode()) {
            registry.addInterceptor(new UsageInterceptor(usageRecorder())).addPathPatterns("/api/**");
        }
    }
}
