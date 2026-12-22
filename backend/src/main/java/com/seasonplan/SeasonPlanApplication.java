package com.seasonplan;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Spring Boot entry point for the SeasonPlan backend. */
@SpringBootApplication
public class SeasonPlanApplication {

  /** Starts the backend with the supplied Spring Boot arguments. */
  public static void main(String[] args) {
    SpringApplication.run(SeasonPlanApplication.class, args);
  }
}
