package com.pinback.application.google.port.out;

import com.pinback.application.google.dto.response.GoogleUserInfoResponse;

public interface GoogleOAuthPort {
	GoogleUserInfoResponse fetchUserInfo(String code);

	GoogleUserInfoResponse fetchUserInfoV3(String code, String uri);
}
