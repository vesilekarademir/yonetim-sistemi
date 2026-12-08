package com.sporligi.yonetimsistemi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
public class YonetimSistemiApplication {

	public static void main(String[] args) {
		SpringApplication.run(YonetimSistemiApplication.class, args);
	}

	/** "Bugün"e bağlı kurallar için saat; testlerde sabit bir saatle (@Primary) değiştirilir. */
	@Bean
	Clock clock() {
		return Clock.systemDefaultZone();
	}

}
