package com.pinback.application.user.usecase.command;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.article.dto.AcornCollectResult;
import com.pinback.application.user.port.out.AcornServicePort;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class ManageAcornUsecase {

	private final AcornServicePort acornServicePort;

	public int getCurrentAcorns(UUID userId) {
		return acornServicePort.getCurrentAcorns(userId);
	}

	public AcornCollectResult tryCollectAcorns(User user) {
		return acornServicePort.tryCollectAcorns(user);
	}
}
