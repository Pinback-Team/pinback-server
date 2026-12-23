package com.pinback.infrastructure.user.service;

import java.time.LocalTime;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.user.port.out.UserUpdateServicePort;
import com.pinback.domain.common.enums.Job;
import com.pinback.domain.user.entity.User;
import com.pinback.infrastructure.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class UserUpdateService implements UserUpdateServicePort {
	private final UserRepository userRepository;

	@Override
	public void updateRemindDefault(UUID userId, LocalTime remindDefault) {
		userRepository.updateRemindDefault(userId, remindDefault);
	}

	@Override
	public User updateUser(User user) {
		return userRepository.save(user);
	}

	@Override
	public void updateProfileImage(UUID userId, String imageProfile) {
		userRepository.updateProfileImage(userId, imageProfile);
	}

	@Override
	public void updateJob(UUID userId, Job job) {
		userRepository.updateJob(userId, job);
	}
}
