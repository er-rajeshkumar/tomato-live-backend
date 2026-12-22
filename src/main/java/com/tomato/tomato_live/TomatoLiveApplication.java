package com.tomato.tomato_live;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableJpaRepositories(basePackages = "com.tomato.tomato_live.repository", considerNestedRepositories = true)
public class TomatoLiveApplication {

	public static void main(String[] args) {
		SpringApplication.run(TomatoLiveApplication.class, args);
	}

}
