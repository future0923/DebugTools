package io.github.future0923.debug.tools.idea.auth.model

data class IdeaUserProfile(
    var id: Long = 0,
    var email: String = "",
    var username: String = "",
    var nickname: String = "",
    var role_code: String = "",
    var role_name: String = "",
)

data class IdeaAuthResult(
    var token: String = "",
    var refresh_token: String = "",
    var user: IdeaUserProfile = IdeaUserProfile(),
)

data class IdeaApiResponse<T>(
    var code: Int = 0,
    var message: String = "",
    var data: T? = null,
)

data class IdeaUpdateCheckResult(
    var latest_version: String = "",
    var current_version: String = "",
    var update_available: Boolean = false,
    var title: String = "",
    var message: String = "",
    var action: IdeaUpdateAction = IdeaUpdateAction(),
    var anonymous: Boolean = true,
    var installation_id: String = "",
)

data class IdeaUpdateAction(
    var type: String = "",
    var plugin_id: String = "",
    var marketplace_url: String = "",
)
