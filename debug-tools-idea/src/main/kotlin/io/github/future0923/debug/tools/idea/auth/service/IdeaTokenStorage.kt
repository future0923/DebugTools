package io.github.future0923.debug.tools.idea.auth.service

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.Credentials
import com.intellij.ide.passwordSafe.PasswordSafe
import io.github.future0923.debug.tools.common.utils.DebugToolsJsonUtils
import io.github.future0923.debug.tools.idea.auth.model.IdeaUserProfile

object IdeaTokenStorage {

    private const val SERVICE_NAME = "DebugTools IDEA"
    private const val ACCESS_TOKEN_USER = "access_token"
    private const val REFRESH_TOKEN_USER = "refresh_token"
    private const val USER_PROFILE_USER = "user_profile"

    fun loadToken(): String? {
        return PasswordSafe.instance.getPassword(attributes(ACCESS_TOKEN_USER))
    }

    fun loadRefreshToken(): String? {
        return PasswordSafe.instance.getPassword(attributes(REFRESH_TOKEN_USER))
    }

    fun loadUser(): IdeaUserProfile? {
        val json = PasswordSafe.instance.getPassword(attributes(USER_PROFILE_USER)) ?: return null
        return runCatching { DebugToolsJsonUtils.toBean(json, IdeaUserProfile::class.java) }.getOrNull()
    }

    fun saveTokens(accessToken: String, refreshToken: String) {
        PasswordSafe.instance[attributes(ACCESS_TOKEN_USER)] = Credentials(ACCESS_TOKEN_USER, accessToken)
        PasswordSafe.instance[attributes(REFRESH_TOKEN_USER)] = Credentials(REFRESH_TOKEN_USER, refreshToken)
    }

    fun saveUser(user: IdeaUserProfile) {
        PasswordSafe.instance[attributes(USER_PROFILE_USER)] = Credentials(
            USER_PROFILE_USER,
            DebugToolsJsonUtils.toJsonStr(user)
        )
    }

    fun clearTokens() {
        PasswordSafe.instance[attributes(ACCESS_TOKEN_USER)] = null
        PasswordSafe.instance[attributes(REFRESH_TOKEN_USER)] = null
        PasswordSafe.instance[attributes(USER_PROFILE_USER)] = null
    }

    private fun attributes(userName: String): CredentialAttributes {
        return CredentialAttributes(SERVICE_NAME, userName)
    }
}
