package com.eclipse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jdbc.JdbcRepositoriesAutoConfiguration;
import org.springframework.data.elasticsearch.repository.config.EnableElasticsearchRepositories;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

@EnableJpaAuditing
@SpringBootApplication(
        exclude = {
                RedisRepositoriesAutoConfiguration.class,  // Redis Repository 자동 설정 비활성화
                JdbcRepositoriesAutoConfiguration.class    // JDBC Repository 자동 설정 비활성화
        }
)
@EnableElasticsearchRepositories(
        basePackages = {
                "com.eclipse.domain.post.repository.elasticsearch"
        }
)
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class EclipseApplication {

    public static void main(String[] args) {
        SpringApplication.run(EclipseApplication.class, args);
    }

}