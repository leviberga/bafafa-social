package com.leviberga.bafafa;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.assertNull;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class BafafaApplicationTests {

	@Autowired ObjectProvider<SeedDataRunner> seed;

	@Test
	void contextLoads() {
		assertNull(seed.getIfAvailable());
	}

}
