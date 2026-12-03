package com.pricing.backend;

import java.io.IOException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OpenApiContractAlignmentTests {

	private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
	private static final ObjectMapper YAML_MAPPER = new ObjectMapper(new YAMLFactory());

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ResourceLoader resourceLoader;

	@Test
	void removesTheBatchOperationAndKeepsConfigurationApisAvailable() throws Exception {
		JsonNode contract = loadContractSpec();
		JsonNode generated = loadGeneratedSpec();
		assertFalse(contract.path("paths").has("/api/v1/batch"));
		assertFalse(generated.path("paths").has("/api/v1/batch"));
		assertFalse(contract.path("components").path("schemas").has("BatchRequest"));
		mockMvc.perform(post("/api/v1/batch").contentType("application/json").content("{}"))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/branches")).andExpect(status().isOk());
	}

	private JsonNode loadContractSpec() throws IOException {
		Resource contract = resourceLoader.getResource("classpath:/static/openapi.yaml");
		return YAML_MAPPER.readTree(contract.getInputStream());
	}

	private JsonNode loadGeneratedSpec() throws Exception {
		MvcResult result = mockMvc.perform(get("/v3/api-docs"))
				.andExpect(status().isOk())
				.andReturn();

		return JSON_MAPPER.readTree(result.getResponse().getContentAsString());
	}
}
