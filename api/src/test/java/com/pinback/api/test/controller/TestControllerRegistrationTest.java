package com.pinback.api.test.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import com.pinback.application.test.usecase.TestUsecase;

class TestControllerRegistrationTest {

	@DisplayName("설정을 생략하면 테스트 컨트롤러가 등록되지 않는다")
	@Test
	void notRegisteredByDefault() {
		try (var context = new AnnotationConfigApplicationContext()) {
			context.setEnvironment(new MockEnvironment());
			context.registerBean(TestUsecase.class, () -> mock(TestUsecase.class));
			context.register(HealthController.class, TestController.class);
			context.refresh();

			assertThat(context.getBeansOfType(TestController.class)).isEmpty();
			assertThat(context.getBeansOfType(HealthController.class)).hasSize(1);
		}
	}
}
