package com.pinback.application.category.usecase.command;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pinback.application.category.dto.command.UpdateCategoryCommand;
import com.pinback.application.category.dto.command.UpdateCategoryCommandV3;
import com.pinback.application.category.dto.response.UpdateCategoryResponse;
import com.pinback.application.category.dto.response.UpdateCategoryResponseV3;
import com.pinback.application.category.port.out.CategoryGetServicePort;
import com.pinback.domain.category.entity.Category;
import com.pinback.domain.category.exception.CategoryNameLengthOverException;
import com.pinback.domain.user.entity.User;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class UpdateCategoryUsecase {

	private final CategoryGetServicePort categoryGetService;

	public UpdateCategoryResponse updateCategory(User user, Long categoryId, UpdateCategoryCommand command) {
		Category category = categoryGetService.getCategoryAndUser(categoryId, user);
		try {
			category.updateName(command.categoryName());
		} catch (CategoryNameLengthOverException e) {
			throw new CategoryNameLengthOverException();
		}

		return UpdateCategoryResponse.from(category);
	}

	public UpdateCategoryResponseV3 updateCategoryV3(User user, Long categoryId, UpdateCategoryCommandV3 command) {
		Category category = categoryGetService.getCategoryAndUser(categoryId, user);
		try {
			category.updateName(command.categoryName());
		} catch (CategoryNameLengthOverException e) {
			throw new CategoryNameLengthOverException();
		}
		category.updateIsPublic(command.isPublic());

		return UpdateCategoryResponseV3.from(category);
	}
}
