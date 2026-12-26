package dev.zanokuro.skychat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkyChatScaffoldTest {

	@Test
	@DisplayName("Mod ID matches fabric.mod.json identifier")
	void modIdIsSkyChat() {
		assertEquals("skychat", SkyChatClient.MOD_ID);
	}

	@Test
	@DisplayName("Test suite runs on Java 25 or newer")
	void runsOnJava25Plus() {
		assertTrue(Runtime.version().feature() >= 25,
				() -> "Expected Java 25+, found " + Runtime.version());
	}
}
