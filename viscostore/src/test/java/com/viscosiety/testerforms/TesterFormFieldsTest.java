package com.viscosiety.testerforms;

import com.viscosiety.contrib.tester.model.HomeRequest;
import com.viscosiety.contrib.tester.model.ResourceRequest;
import com.viscosiety.contrib.tester.model.TransactionRequest;
import com.viscosiety.contrib.tester.mvc.AnnotationMethodHandlerAdapterConfigurer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The tester UI answers without a login, so its forms may only take their own fields: Spring's data binding would
 * otherwise walk any property path a caller sends (CVE-2026-59282). Runs through Spring MVC with the tester's own
 * binding setup. In a package of its own: the store scans the tester's packages, test classes included.
 */
class TesterFormFieldsTest {

	private static Object bound;

	@RestController
	static class Forms {
		@RequestMapping("/home")
		void home(HomeRequest theRequest) {
			bound = theRequest;
		}

		@RequestMapping("/resource")
		void resource(ResourceRequest theRequest) {
			bound = theRequest;
		}

		@RequestMapping("/transaction")
		void transaction(TransactionRequest theRequest, @RequestParam("limit") int theLimit) {
			bound = List.of(theRequest, theLimit);
		}
	}

	@Configuration
	@EnableWebMvc
	static class Config {
		@Bean
		Forms forms() {
			return new Forms();
		}

		@Bean
		AnnotationMethodHandlerAdapterConfigurer configurer(RequestMappingHandlerAdapter theAdapter) {
			return new AnnotationMethodHandlerAdapterConfigurer(theAdapter);
		}
	}

	private MockMvc myMvc;

	@BeforeEach
	void start() {
		bound = null;
		AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
		context.setServletContext(new MockServletContext());
		context.register(Config.class);
		context.refresh();
		myMvc = MockMvcBuilders.webAppContextSetup(context).build();
	}

	@Test
	void everyFormStillTakesItsOwnFields() throws Exception {
		myMvc.perform(post("/home").param("encoding", "json").param("pretty", "true").param("_summary", "count")
				.param("resource", "Patient").param("serverId", "home").param("username", "u").param("password", "p"))
			.andExpect(status().isOk());
		HomeRequest home = (HomeRequest) bound;
		assertEquals(List.of("json", "true", "count", "Patient", "home", "u", "p"), List.of(home.getEncoding(), home.getPretty(),
			home.get_summary(), home.getResource(), home.getServerId(), home.getUsername(), home.getPassword()));

		myMvc.perform(post("/resource").param("updateId", "1").param("updateVid", "2").param("encoding", "xml")).andExpect(status().isOk());
		ResourceRequest resource = (ResourceRequest) bound;
		assertEquals(List.of("1", "2", "xml"), List.of(resource.getUpdateId(), resource.getUpdateVid(), resource.getEncoding()));

		myMvc.perform(post("/transaction").param("transactionBody", "{}").param("serverId", "home").param("limit", "5")).andExpect(status().isOk());
		TransactionRequest transaction = (TransactionRequest) ((List<?>) bound).get(0);
		assertEquals(List.of("{}", "home"), List.of(transaction.getTransactionBody(), transaction.getServerId()));
		assertEquals(5, ((List<?>) bound).get(1), "plain request parameters are untouched");
	}

	@Test
	void aPathIntoAFieldIsIgnored() throws Exception {
		myMvc.perform(post("/home").param("encoding.bytes[5]", "1").param("username.bytes[2147483647]", "1").param("resource", "Patient"))
			.andExpect(status().isOk());
		HomeRequest home = (HomeRequest) bound;
		assertNull(home.getEncoding(), "the path was walked: the field was created to get at its inside");
		assertNull(home.getUsername());
		assertEquals("Patient", home.getResource());
	}

	@Test
	void manyHostilePathsCostNothing() throws Exception {
		MockHttpServletRequestBuilder request = post("/home");
		for (int i = 0; i < 1000; i++) {
			request.param("encoding.bytes[" + (Integer.MAX_VALUE - i) + "]", "1");
			request.param("class.module.classLoader.resources[" + i + "]", "x");
			request.param("a" + i + ".b".repeat(500), "x");
			request.param("resource" + "[0]".repeat(200) + i, "x");
		}
		long start = System.nanoTime();
		assertTimeout(Duration.ofSeconds(5), () -> myMvc.perform(request).andExpect(status().isOk()));
		System.out.println("hostile request took " + (System.nanoTime() - start) / 1_000_000 + " ms");
		assertNull(((HomeRequest) bound).getEncoding());
	}
}
