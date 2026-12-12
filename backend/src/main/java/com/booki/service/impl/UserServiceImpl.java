package com.booki.service.impl;

import com.booki.domain.User;
import com.booki.dto.UpdateUserRequest;
import com.booki.dto.UserResponse;
import com.booki.email.EmailList;
import com.booki.email.ReportRecipientResolver;
import com.booki.repository.UserRepository;
import com.booki.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;


@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final ReportRecipientResolver reportRecipientResolver;

    @Override
    public UserResponse getCurrentUser(Long userId) {
        return toResponse(userRepository.findById(userId).orElseThrow());
    }

    @Override
    public UserResponse updateCurrentUser(Long userId, UpdateUserRequest request) {
        User user = userRepository.findById(userId).orElseThrow();

        if (request.getName() != null && !request.getName().isBlank()) {
            user.setName(request.getName().trim());
        }
        if (request.getDefaultReportEmail() != null) {
            String trimmed = request.getDefaultReportEmail().trim();
            if (trimmed.isEmpty()) {
                user.setDefaultReportEmail(null);
            } else if (EmailList.isValid(trimmed)) {
                user.setDefaultReportEmail(EmailList.normalize(trimmed));
            } else {
                throw new IllegalArgumentException(
                        "defaultReportEmail must be one or more valid addresses separated by ';'");
            }
        }

        userRepository.save(user);
        return toResponse(user);
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getName(), user.getCreatedAt(),
                user.getDefaultReportEmail(), reportRecipientResolver.resolveDefault(user));
    }
}
