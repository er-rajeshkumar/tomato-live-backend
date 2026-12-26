package com.tomato.tomato_live;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class FrontendSecurityTest {

	@Test
	void appJsDoesNotUseUnsafeHtmlOrScriptExecutionPrimitives() throws IOException {
		String appJs = Files.readString(Path.of("src/main/resources/static/app.js"), StandardCharsets.UTF_8);
		assertFalse(appJs.contains("innerHTML"), "app.js must not use innerHTML with dynamic data");
		assertFalse(appJs.contains("eval("), "app.js must not use eval");
		assertFalse(appJs.toLowerCase(java.util.Locale.ROOT).contains("javascript:"),
				"app.js must not build javascript: URLs");
	}
}
