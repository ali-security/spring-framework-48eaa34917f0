/*
 * Copyright 2002-2024 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.web.servlet.view.script;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.script.Invocable;
import javax.script.ScriptEngine;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.beans.DirectFieldAccessor;
import org.springframework.context.ApplicationContextException;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.testfixture.servlet.MockHttpServletRequest;
import org.springframework.web.testfixture.servlet.MockHttpServletResponse;
import org.springframework.web.testfixture.servlet.MockServletContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.InstanceOfAssertFactories.BOOLEAN;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * Unit tests for {@link ScriptTemplateView}.
 */
class ScriptTemplateViewTests {

	private static final String CLASSPATH_SCRIPT_LOCATION = "classpath:org/springframework/web/servlet/view/script/";

	private static final String OUTSIDE_LOCATION = "classpath:org/springframework/web/servlet/view/testviews.properties";

	private ScriptTemplateView view;

	private ScriptTemplateConfigurer configurer;

	private StaticWebApplicationContext wac;


	@BeforeEach
	void setup() {
		this.configurer = new ScriptTemplateConfigurer();
		this.wac = new StaticWebApplicationContext();
		this.wac.getBeanFactory().registerSingleton("scriptTemplateConfigurer", this.configurer);
		this.view = new ScriptTemplateView();
	}


	@Test
	void missingTemplate() throws Exception {
		MockServletContext servletContext = new MockServletContext();
		this.wac.setServletContext(servletContext);
		this.wac.refresh();
		this.view.setResourceLoaderPath("classpath:org/springframework/web/servlet/view/script/");
		this.view.setUrl("missing.txt");
		this.view.setEngine(mock(InvocableScriptEngine.class));
		this.configurer.setRenderFunction("render");
		this.view.setApplicationContext(this.wac);
		assertThat(this.view.checkResource(Locale.ENGLISH)).isFalse();
	}

	@Test
	void missingScriptTemplateConfig() {
		assertThatExceptionOfType(ApplicationContextException.class).isThrownBy(() ->
						this.view.setApplicationContext(new StaticApplicationContext()))
				.withMessageContaining("ScriptTemplateConfig");
	}

	@Test
	void detectScriptTemplateConfigWithEngine() {
		InvocableScriptEngine engine = mock(InvocableScriptEngine.class);
		this.configurer.setEngine(engine);
		this.configurer.setRenderObject("Template");
		this.configurer.setRenderFunction("render");
		this.configurer.setContentType(MediaType.TEXT_PLAIN_VALUE);
		this.configurer.setCharset(StandardCharsets.ISO_8859_1);
		this.configurer.setSharedEngine(true);

		DirectFieldAccessor accessor = new DirectFieldAccessor(this.view);
		this.view.setApplicationContext(this.wac);
		assertThat(accessor.getPropertyValue("engine")).isEqualTo(engine);
		assertThat(accessor.getPropertyValue("renderObject")).isEqualTo("Template");
		assertThat(accessor.getPropertyValue("renderFunction")).isEqualTo("render");
		assertThat(accessor.getPropertyValue("contentType")).isEqualTo(MediaType.TEXT_PLAIN_VALUE);
		assertThat(accessor.getPropertyValue("charset")).isEqualTo(StandardCharsets.ISO_8859_1);
		assertThat(accessor.getPropertyValue("sharedEngine")).asInstanceOf(BOOLEAN).isTrue();
	}

	@Test
	void detectScriptTemplateConfigWithEngineName() {
		this.configurer.setEngineName("jython");
		this.configurer.setRenderObject("Template");
		this.configurer.setRenderFunction("render");

		DirectFieldAccessor accessor = new DirectFieldAccessor(this.view);
		this.view.setApplicationContext(this.wac);
		assertThat(accessor.getPropertyValue("engineName")).isEqualTo("jython");
		assertThat(accessor.getPropertyValue("engine")).isNotNull();
		assertThat(accessor.getPropertyValue("renderObject")).isEqualTo("Template");
		assertThat(accessor.getPropertyValue("renderFunction")).isEqualTo("render");
		assertThat(accessor.getPropertyValue("contentType")).isEqualTo(MediaType.TEXT_HTML_VALUE);
		assertThat(accessor.getPropertyValue("charset")).isEqualTo(StandardCharsets.UTF_8);
	}

	@Test
	void customEngineAndRenderFunction() {
		ScriptEngine engine = mock(InvocableScriptEngine.class);
		given(engine.get("key")).willReturn("value");
		this.view.setEngine(engine);
		this.view.setRenderFunction("render");
		this.view.setApplicationContext(this.wac);
		engine = this.view.getEngine();
		assertThat(engine).isNotNull();
		assertThat(engine.get("key")).isEqualTo("value");
		DirectFieldAccessor accessor = new DirectFieldAccessor(this.view);
		assertThat(accessor.getPropertyValue("renderObject")).isNull();
		assertThat(accessor.getPropertyValue("renderFunction")).isEqualTo("render");
		assertThat(accessor.getPropertyValue("charset")).isEqualTo(StandardCharsets.UTF_8);
	}

	@Test
	void nonSharedEngine() throws Exception {
		int iterations = 20;
		this.view.setEngineName("jython");
		this.view.setRenderFunction("render");
		this.view.setSharedEngine(false);
		this.view.setApplicationContext(this.wac);
		ExecutorService executor = Executors.newFixedThreadPool(4);
		List<Future<Boolean>> results = new ArrayList<>();
		for (int i = 0; i < iterations; i++) {
			results.add(executor.submit(() -> view.getEngine() != null));
		}
		assertThat(results.size()).isEqualTo(iterations);
		for (int i = 0; i < iterations; i++) {
			assertThat((boolean) results.get(i).get()).isTrue();
		}
		executor.shutdown();
	}

	@Test
	void nonInvocableScriptEngine() {
		this.view.setEngine(mock(ScriptEngine.class));
		this.view.setApplicationContext(this.wac);
	}

	@Test
	void nonInvocableScriptEngineWithRenderFunction() {
		this.view.setEngine(mock(ScriptEngine.class));
		this.view.setRenderFunction("render");
		assertThatIllegalArgumentException().isThrownBy(() ->
				this.view.setApplicationContext(this.wac));
	}

	@Test
	void engineAndEngineNameBothDefined() {
		this.view.setEngine(mock(InvocableScriptEngine.class));
		this.view.setEngineName("test");
		this.view.setRenderFunction("render");
		assertThatIllegalArgumentException().isThrownBy(() ->
						this.view.setApplicationContext(this.wac))
				.withMessageContaining("You should define either 'engine', 'engineSupplier', or 'engineName'.");
	}

	@Test  // gh-23258
	void engineAndEngineSupplierBothDefined() {
		ScriptEngine engine = mock(InvocableScriptEngine.class);
		this.view.setEngineSupplier(() -> engine);
		this.view.setEngine(engine);
		this.view.setRenderFunction("render");
		assertThatIllegalArgumentException().isThrownBy(() ->
						this.view.setApplicationContext(this.wac))
				.withMessageContaining("You should define either 'engine', 'engineSupplier', or 'engineName'.");
	}

	@Test  // gh-23258
	void engineNameAndEngineSupplierBothDefined() {
		this.view.setEngineSupplier(() -> mock(InvocableScriptEngine.class));
		this.view.setEngineName("test");
		this.view.setRenderFunction("render");
		assertThatIllegalArgumentException().isThrownBy(() ->
						this.view.setApplicationContext(this.wac))
				.withMessageContaining("You should define either 'engine', 'engineSupplier', or 'engineName'.");
	}

	@Test
	void engineSetterAndNonSharedEngine() {
		this.view.setEngine(mock(InvocableScriptEngine.class));
		this.view.setRenderFunction("render");
		this.view.setSharedEngine(false);
		assertThatIllegalArgumentException().isThrownBy(() ->
						this.view.setApplicationContext(this.wac))
				.withMessageContaining("sharedEngine");
	}

	@Test // SPR-14210
	void resourceLoaderPath() throws Exception {
		MockServletContext servletContext = new MockServletContext();
		this.wac.setServletContext(servletContext);
		this.wac.refresh();
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setAttribute(DispatcherServlet.WEB_APPLICATION_CONTEXT_ATTRIBUTE, this.wac);
		MockHttpServletResponse response = new MockHttpServletResponse();
		Map<String, Object> model = new HashMap<>();
		InvocableScriptEngine engine = mock(InvocableScriptEngine.class);
		given(engine.invokeFunction(any(), any(), any(), any())).willReturn("foo");
		this.view.setEngine(engine);
		this.view.setRenderFunction("render");
		this.view.setApplicationContext(this.wac);
		this.view.setUrl("org/springframework/web/servlet/view/script/empty.txt");
		this.view.render(model, request, response);
		assertThat(response.getContentAsString()).isEqualTo("foo");
		DirectFieldAccessor viewAccessor = new DirectFieldAccessor(this.view);
		String[] resourceLoaderPaths = (String[]) viewAccessor.getPropertyValue("resourceLoaderPaths");
		assertThat(resourceLoaderPaths).containsExactly("classpath:");

		response = new MockHttpServletResponse();
		this.view.setResourceLoaderPath("classpath:org/springframework/web/servlet/view/script/");
		this.view.setUrl("empty.txt");
		this.view.render(model, request, response);
		assertThat(response.getContentAsString()).isEqualTo("foo");
		resourceLoaderPaths = (String[]) viewAccessor.getPropertyValue("resourceLoaderPaths");
		assertThat(resourceLoaderPaths).containsExactly("classpath:org/springframework/web/servlet/view/script/");

		response = new MockHttpServletResponse();
		this.view.setResourceLoaderPath("classpath:org/springframework/web/servlet/view/script");
		this.view.setUrl("empty.txt");
		this.view.render(model, request, response);
		assertThat(response.getContentAsString()).isEqualTo("foo");
		resourceLoaderPaths = (String[]) viewAccessor.getPropertyValue("resourceLoaderPaths");
		assertThat(resourceLoaderPaths).containsExactly("classpath:org/springframework/web/servlet/view/script/");
	}

	@Test  // gh-35933
	void getResourceIsRestrictedToResourceLoaderPath() throws Exception {
		MockServletContext servletContext = new MockServletContext();
		this.wac.setServletContext(servletContext);
		this.wac.refresh();
		this.view.setEngine(mock(InvocableScriptEngine.class));
		this.configurer.setRenderFunction("render");
		this.view.setResourceLoaderPath("classpath:org/springframework/web/servlet/view/script/");
		this.view.setApplicationContext(this.wac);

		// A template that really is under the configured location still resolves.
		assertThat(this.view.getResource("empty.txt")).isNotNull();

		// "log4j2-test.xml" sits at the classpath root, i.e. outside the configured location.
		for (String location : escapeLocations("log4j2-test.xml")) {
			assertThat(this.view.getResource(location)).as(location).isNull();
		}
	}

	@Test  // CVE-2026-22737
	void getResourceRejectsRelativeTraversal() {
		initViewWithResourceLoaderPath(CLASSPATH_SCRIPT_LOCATION);

		// Sanity check: the traversal target does exist, one level above the configured location.
		assertThat(this.wac.getResource(OUTSIDE_LOCATION).exists()).isTrue();
		// A template inside the configured location is still resolved.
		assertThat(this.view.getResource("empty.txt")).isNotNull();

		assertThat(this.view.getResource("../testviews.properties")).isNull();
		assertThat(this.view.getResource("jython/../../testviews.properties")).isNull();
		assertThat(this.view.getResource("/../testviews.properties")).isNull();
		assertThat(this.view.getResource("  /  /../testviews.properties")).isNull();
		assertThat(this.view.getResource("..\\testviews.properties")).isNull();
	}

	@Test  // CVE-2026-22737
	void getResourceRejectsTraversalWithFileLocation(@TempDir Path rootDir) throws Exception {
		Path templateDir = createTemplateDirectory(rootDir);
		initViewWithResourceLoaderPath(templateDir.toUri().toString());

		// A template inside the configured location is still resolved.
		assertThat(this.view.getResource("template.html")).isNotNull();

		assertThat(this.view.getResource("../secret.txt")).isNull();
		assertThat(this.view.getResource("..\\secret.txt")).isNull();
		assertThat(this.view.getResource("%2e%2e/secret.txt")).isNull();
		assertThat(this.view.getResource("%2e%2e%2fsecret.txt")).isNull();
		assertThat(this.view.getResource("%252e%252e%252fsecret.txt")).isNull();
	}

	@Test  // CVE-2026-22737
	void getResourceRejectsUrlAndPrefixedLocations(@TempDir Path rootDir) throws Exception {
		Path templateDir = createTemplateDirectory(rootDir);
		String secretUrl = rootDir.resolve("secret.txt").toUri().toString();
		initViewWithResourceLoaderPath(CLASSPATH_SCRIPT_LOCATION);

		assertThat(this.view.getResource(OUTSIDE_LOCATION)).isNull();
		assertThat(this.view.getResource(this.wac.getResource(OUTSIDE_LOCATION).getURL().toString())).isNull();
		assertThat(this.view.getResource("classpath:/log4j2-test.xml")).isNull();
		assertThat(this.view.getResource(secretUrl)).isNull();
		assertThat(this.view.getResource("/" + secretUrl)).isNull();
		assertThat(this.view.getResource("url:" + secretUrl)).isNull();

		initViewWithResourceLoaderPath(templateDir.toUri().toString());
		assertThat(this.view.getResource(secretUrl)).isNull();
		assertThat(this.view.getResource("url:" + secretUrl)).isNull();
	}

	@Test  // CVE-2026-22737
	void getResourceRejectsWebInfAndMetaInfLocations(@TempDir Path rootDir) throws Exception {
		Path templateDir = createTemplateDirectory(rootDir);
		initViewWithResourceLoaderPath(templateDir.toUri().toString());

		assertThat(this.view.getResource("WEB-INF/web.xml")).isNull();
		assertThat(this.view.getResource("/WEB-INF/web.xml")).isNull();
		assertThat(this.view.getResource("META-INF/MANIFEST.MF")).isNull();
		assertThat(this.view.getResource("%57EB-INF/web.xml")).isNull();

		initViewWithResourceLoaderPath("classpath:org/springframework/web/context/");
		assertThat(this.view.getResource("WEB-INF/test-servlet.xml")).isNull();

		initViewWithResourceLoaderPath("classpath:");
		assertThat(this.view.getResource("META-INF/MANIFEST.MF")).isNull();
		assertThat(this.view.getResource("/META-INF/MANIFEST.MF")).isNull();
	}

	@Test  // CVE-2026-22737
	void getResourceRejectsEmptyLocation() {
		initViewWithResourceLoaderPath(CLASSPATH_SCRIPT_LOCATION);

		assertThat(this.view.getResource("")).isNull();
		assertThat(this.view.getResource("   ")).isNull();
		assertThat(this.view.getResource("%20")).isNull();
	}

	@Test  // CVE-2026-22737
	void renderRejectsTraversalTemplateUrl() throws Exception {
		initViewWithResourceLoaderPath(CLASSPATH_SCRIPT_LOCATION);

		this.view.setUrl("../testviews.properties");
		assertThat(this.view.checkResource(Locale.ENGLISH)).isFalse();

		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setAttribute(DispatcherServlet.WEB_APPLICATION_CONTEXT_ATTRIBUTE, this.wac);
		assertThatExceptionOfType(IllegalStateException.class)
				.isThrownBy(() -> this.view.render(new HashMap<>(), request, new MockHttpServletResponse()))
				.withMessageContaining("not found");
	}

	@Test // SPR-13379
	void contentType() throws Exception {
		MockServletContext servletContext = new MockServletContext();
		this.wac.setServletContext(servletContext);
		this.wac.refresh();
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setAttribute(DispatcherServlet.WEB_APPLICATION_CONTEXT_ATTRIBUTE, this.wac);
		MockHttpServletResponse response = new MockHttpServletResponse();
		Map<String, Object> model = new HashMap<>();
		this.view.setEngine(mock(InvocableScriptEngine.class));
		this.view.setRenderFunction("render");
		this.view.setResourceLoaderPath("classpath:org/springframework/web/servlet/view/script/");
		this.view.setUrl("empty.txt");
		this.view.setApplicationContext(this.wac);

		this.view.render(model, request, response);
		assertThat(response.getHeader(HttpHeaders.CONTENT_TYPE)).isEqualTo((MediaType.TEXT_HTML_VALUE + ";charset=" +
				StandardCharsets.UTF_8));

		response = new MockHttpServletResponse();
		this.view.setContentType(MediaType.TEXT_PLAIN_VALUE);
		this.view.render(model, request, response);
		assertThat(response.getHeader(HttpHeaders.CONTENT_TYPE)).isEqualTo((MediaType.TEXT_PLAIN_VALUE + ";charset=" +
				StandardCharsets.UTF_8));

		response = new MockHttpServletResponse();
		this.view.setCharset(StandardCharsets.ISO_8859_1);
		this.view.render(model, request, response);
		assertThat(response.getHeader(HttpHeaders.CONTENT_TYPE)).isEqualTo((MediaType.TEXT_PLAIN_VALUE + ";charset=" +
				StandardCharsets.ISO_8859_1));

	}

	@Test  // gh-23258
	void engineSupplierWithSharedEngine() {
		this.configurer.setEngineSupplier(() -> mock(InvocableScriptEngine.class));
		this.configurer.setRenderObject("Template");
		this.configurer.setRenderFunction("render");
		this.configurer.setSharedEngine(true);

		DirectFieldAccessor accessor = new DirectFieldAccessor(this.view);
		this.view.setApplicationContext(this.wac);
		ScriptEngine engine1 = this.view.getEngine();
		ScriptEngine engine2 = this.view.getEngine();
		assertThat(engine1).isNotNull();
		assertThat(engine2).isNotNull();
		assertThat(accessor.getPropertyValue("renderObject")).isEqualTo("Template");
		assertThat(accessor.getPropertyValue("renderFunction")).isEqualTo("render");
		assertThat(accessor.getPropertyValue("sharedEngine")).asInstanceOf(BOOLEAN).isTrue();
	}

	@Test  // gh-23258
	void engineSupplierWithNonSharedEngine() {
		this.configurer.setEngineSupplier(() -> mock(InvocableScriptEngine.class));
		this.configurer.setRenderObject("Template");
		this.configurer.setRenderFunction("render");
		this.configurer.setSharedEngine(false);

		DirectFieldAccessor accessor = new DirectFieldAccessor(this.view);
		this.view.setApplicationContext(this.wac);
		ScriptEngine engine1 = this.view.getEngine();
		ScriptEngine engine2 = this.view.getEngine();
		assertThat(engine1).isNotNull();
		assertThat(engine2).isNotNull();
		assertThat(accessor.getPropertyValue("renderObject")).isEqualTo("Template");
		assertThat(accessor.getPropertyValue("renderFunction")).isEqualTo("render");
		assertThat(accessor.getPropertyValue("sharedEngine")).asInstanceOf(BOOLEAN).isFalse();
	}

	private void initViewWithResourceLoaderPath(String resourceLoaderPath) {
		if (!this.wac.isActive()) {
			this.wac.setServletContext(new MockServletContext());
			this.wac.refresh();
		}
		this.view = new ScriptTemplateView();
		this.view.setEngine(mock(InvocableScriptEngine.class));
		this.view.setRenderFunction("render");
		this.view.setResourceLoaderPath(resourceLoaderPath);
		this.view.setApplicationContext(this.wac);
	}

	/**
	 * Create a "templates" directory under the given root, with a template
	 * inside it, protected {@code WEB-INF} / {@code META-INF} content inside it,
	 * and a secret file next to it, i.e. outside the template directory.
	 */
	private static Path createTemplateDirectory(Path rootDir) throws IOException {
		Path templateDir = Files.createDirectories(rootDir.resolve("templates"));
		Files.writeString(templateDir.resolve("template.html"), "template");
		Files.writeString(Files.createDirectories(templateDir.resolve("WEB-INF")).resolve("web.xml"), "web.xml");
		Files.writeString(Files.createDirectories(templateDir.resolve("META-INF")).resolve("MANIFEST.MF"), "manifest");
		Files.writeString(rootDir.resolve("secret.txt"), "secret");
		return templateDir;
	}

	/**
	 * Directory traversal vectors trying to reach {@code target}, which is expected
	 * to live outside the configured {@code resourceLoaderPath}.
	 */
	private static List<String> escapeLocations(String target) throws IOException {
		List<String> locations = new ArrayList<>();
		locations.add("/" + target);
		locations.add(target);
		locations.add("../" + target);
		locations.add("../../../../../../" + target);
		locations.add("..\\..\\..\\..\\..\\..\\" + target);
		locations.add("..%2f..%2f..%2f..%2f..%2f..%2f" + target);
		locations.add("%252e%252e%252f%252e%252e%252f%252e%252e%252f%252e%252e%252f" + target);
		locations.add("classpath:/" + target);
		locations.add(new ClassPathResource(target).getURL().toString());
		return locations;
	}

	private interface InvocableScriptEngine extends ScriptEngine, Invocable {
	}

}
