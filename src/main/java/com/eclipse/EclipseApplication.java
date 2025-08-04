package com.eclipse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@EnableJpaAuditing
@SpringBootApplication
public class EclipseApplication {

	public static void main(String[] args) {
		SpringApplication.run(EclipseApplication.class, args);
	}

}
