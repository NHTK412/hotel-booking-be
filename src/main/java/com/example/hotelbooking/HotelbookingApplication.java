package com.example.hotelbooking;

import java.util.TimeZone;

import org.slf4j.Logger;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.example.hotelbooking.util.BookingPolicyConstants;

import jakarta.annotation.PostConstruct;

@SpringBootApplication
@EnableScheduling
@EnableJpaAuditing
public class HotelbookingApplication {

	@PostConstruct
	public void initTimezone() {
		TimeZone.setDefault(TimeZone.getTimeZone(BookingPolicyConstants.SYSTEM_ZONE_ID));
	}

	public static void main(String[] args) {
		TimeZone.setDefault(TimeZone.getTimeZone(BookingPolicyConstants.SYSTEM_ZONE_ID));
		SpringApplication.run(HotelbookingApplication.class, args);
		Logger logger = org.slf4j.LoggerFactory.getLogger(HotelbookingApplication.class);
		logger.info("Hotel Booking Application started successfully (Timezone: {}).", BookingPolicyConstants.SYSTEM_TIMEZONE);
	}

}
