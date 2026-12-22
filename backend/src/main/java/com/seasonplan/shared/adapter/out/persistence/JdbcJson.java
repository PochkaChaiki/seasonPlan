package com.seasonplan.shared.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

/** PostgreSQL implementation of the JSON contract. */
public final class JdbcJson {
  private JdbcJson() {}

  /** Writes the object mapper. */
  public static String write(ObjectMapper objectMapper, Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException error) {
      throw new IllegalArgumentException("Could not serialize JSON value", error);
    }
  }

  /** Reads the string map. */
  public static Map<String, String> readStringMap(ObjectMapper objectMapper, String json) {
    try {
      return objectMapper.readValue(json, new TypeReference<>() {});
    } catch (JsonProcessingException error) {
      throw new IllegalArgumentException("Could not deserialize string map", error);
    }
  }

  /** Reads the double map. */
  public static Map<String, Double> readDoubleMap(ObjectMapper objectMapper, String json) {
    try {
      return objectMapper.readValue(json, new TypeReference<>() {});
    } catch (JsonProcessingException error) {
      throw new IllegalArgumentException("Could not deserialize numeric map", error);
    }
  }
}
