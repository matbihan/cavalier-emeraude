package fr.matthieu_lebihan.echecs.network

/**
 * Appels nommés de l'API, un par route du serveur (`server/src/Kernel.php`).
 * `tokenProvider` fournit le jeton de session ; `onUnauthorized` est appelé quand le serveur le refuse.
 */
class OnlineApi(
    val client: ApiClient,
    private val tokenProvider: () -> String?,
    private val onUnauthorized: () -> Unit,
) {
    /** Appel authentifié. Une session refusée par le serveur déconnecte localement. */
    suspend inline fun <reified R> request(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        body: JsonBody? = null,
        timeoutSeconds: Long = 15,
    ): R {
        val token = currentToken() ?: throw ApiError.unauthenticated()
        try {
            return client.send(method, path, query, body, token, timeoutSeconds)
        } catch (e: ApiError) {
            if (e.status == 401) sessionRefused()
            throw e
        }
    }

    @PublishedApi internal fun currentToken(): String? = tokenProvider()
    @PublishedApi internal fun sessionRefused() = onUnauthorized()

    // Public
    suspend fun health(): HealthResponse = client.send("GET", "/health", token = null)
    suspend fun register(email: String, username: String, password: String): AuthResponse =
        client.send("POST", "/auth/register", body = JsonBody.of(RegisterRequest(email, username, password)), token = null)
    suspend fun login(email: String, password: String): AuthResponse =
        client.send("POST", "/auth/login", body = JsonBody.of(LoginRequest(email, password)), token = null)
    suspend fun google(idToken: String, nonce: String): AuthResponse =
        client.send("POST", "/auth/google", body = JsonBody.of(GoogleSignInRequest(idToken, nonce)), token = null)
    suspend fun forgotPassword(email: String): OkResponse =
        client.send("POST", "/auth/password/forgot", body = JsonBody.of(EmailRequest(email)), token = null)
    suspend fun resetPassword(email: String, code: String, password: String): AuthResponse =
        client.send("POST", "/auth/password/reset", body = JsonBody.of(PasswordResetRequest(email, code, password)), token = null)

    // Compte
    suspend fun logout(): OkResponse = request("POST", "/auth/logout")

    /** Ferme toutes les autres sessions du compte. */
    suspend fun logoutOthers(): OkResponse = request("POST", "/auth/logout-others")
    suspend fun me(): MeResponse = request("GET", "/me")
    suspend fun updateProfile(username: String? = null, avatar: String? = null): UserEnvelope =
        request("PATCH", "/me", body = JsonBody.of(ProfileUpdateRequest(username, avatar)))
    suspend fun sendVerificationCode(): OkResponse = request("POST", "/me/email/send-code", body = JsonBody.empty)
    suspend fun verifyEmail(code: String): UserEnvelope = request("POST", "/me/email/verify", body = JsonBody.of(CodeRequest(code)))
    suspend fun ratingHistory(category: String): RatingHistory = request("GET", "/me/ratings/history", mapOf("category" to category))
    suspend fun deleteAccount(password: String): OkResponse = request("POST", "/me/delete", body = JsonBody.of(PasswordRequest(password)))
    /** Enregistre ou met à jour cet appareil pour les notifications distantes (idempotent). */
    suspend fun registerDevice(endpoint: String, publicKey: String, authSecret: String, families: List<String>): OkResponse =
        request("PUT", "/me/devices", body = JsonBody.of(DeviceRequest(endpoint, DeviceKeys(publicKey, authSecret), families)))
    /** À appeler avant [logout] : l'appareil ne doit plus être prévenu pour ce compte. */
    suspend fun unregisterDevice(endpoint: String): OkResponse =
        request("DELETE", "/me/devices", body = JsonBody.of(DeviceTokenBody(endpoint)))
    suspend fun leaderboard(category: String): LeaderboardResponse = request("GET", "/leaderboard", mapOf("category" to category))

    // Appariement et invitations
    suspend fun seek(initialMs: Int, incrementMs: Int): SeekStatus =
        request("POST", "/seeks", body = JsonBody.of(TimeControlRequest(initialMs, incrementMs)))
    suspend fun pollSeek(): SeekStatus = request("GET", "/seeks/current")
    suspend fun cancelSeek(): OkResponse = request("DELETE", "/seeks/current")
    suspend fun createInvitation(initialMs: Int, incrementMs: Int, color: String): InvitationEnvelope =
        request("POST", "/invitations", body = JsonBody.of(TimeControlRequest(initialMs, incrementMs, color)))
    suspend fun invitation(code: String): InvitationEnvelope = request("GET", "/invitations/$code")
    suspend fun acceptInvitation(code: String): InvitationEnvelope = request("POST", "/invitations/$code/accept")
    suspend fun cancelInvitation(code: String): OkResponse = request("DELETE", "/invitations/$code")

    // Parties
    /** `since` non nul : interrogation longue, la réponse n'arrive qu'à un changement ou au bout de 20 s. */
    suspend fun game(id: String, since: Int? = null): GameEnvelope =
        if (since == null) request("GET", "/games/$id", timeoutSeconds = 35)
        else request("GET", "/games/$id", mapOf("since" to "$since", "wait" to "20"), timeoutSeconds = 35)
    suspend fun move(id: String, uci: String, ply: Int): GameEnvelope =
        request("POST", "/games/$id/move", body = JsonBody.of(MoveRequest(uci, ply)))
    /** `action` : `resign`, `draw/offer`, `draw/accept`, `draw/decline` ou `rematch`. */
    suspend fun gameAction(id: String, action: String): GameEnvelope = request("POST", "/games/$id/$action")

    // Amis, messages, défis
    suspend fun inbox(): InboxResponse = request("GET", "/inbox")
    suspend fun searchUsers(text: String): UserSearchResponse = request("GET", "/users", mapOf("q" to text))
    suspend fun friends(): FriendsResponse = request("GET", "/friends")
    suspend fun requestFriend(userId: String): RelationResponse = request("POST", "/friends", body = JsonBody.of(UserIdBody(userId)))
    suspend fun acceptFriend(userId: String): RelationResponse = request("POST", "/friends/$userId/accept")
    suspend fun removeFriend(userId: String): OkResponse = request("DELETE", "/friends/$userId")
    suspend fun conversation(friendId: String): ConversationResponse = request("GET", "/friends/$friendId/messages")
    suspend fun sendMessage(friendId: String, body: String): ConversationResponse =
        request("POST", "/friends/$friendId/messages", body = JsonBody.of(MessageBody(body)))
    suspend fun challenge(friendId: String, initialMs: Int, incrementMs: Int): ChallengeEnvelope =
        request("POST", "/friends/$friendId/challenge", body = JsonBody.of(TimeControlRequest(initialMs, incrementMs)))
    suspend fun challengeStatus(id: String): ChallengeEnvelope = request("GET", "/challenges/$id")
    suspend fun acceptChallenge(id: String): ChallengeEnvelope = request("POST", "/challenges/$id/accept")
    suspend fun declineChallenge(id: String): OkResponse = request("DELETE", "/challenges/$id")

    // Parties par correspondance
    suspend fun correspondence(): CorrespondenceList = request("GET", "/correspondence")
    suspend fun proposeCorrespondence(friendId: String, daysPerMove: Int): CorrespondenceProposalEnvelope =
        request("POST", "/correspondence/proposals", body = JsonBody.of(CorrespondenceProposalBody(friendId, daysPerMove)))
    suspend fun acceptCorrespondence(id: String): CorrespondenceAccepted = request("POST", "/correspondence/proposals/$id/accept")
    /** Refuse une proposition reçue, ou annule une proposition envoyée. */
    suspend fun declineCorrespondence(id: String): OkResponse = request("DELETE", "/correspondence/proposals/$id")

    // Blocage et signalement
    suspend fun blocked(): UserSearchResponse = request("GET", "/blocks")
    suspend fun block(userId: String): OkResponse = request("POST", "/blocks", body = JsonBody.of(UserIdBody(userId)))
    suspend fun unblock(userId: String): OkResponse = request("DELETE", "/blocks/$userId")
    suspend fun report(userId: String, reason: String, details: String?, gameId: String?): OkResponse =
        request("POST", "/reports", body = JsonBody.of(ReportBody(userId, reason, details?.takeIf { it.isNotBlank() }, gameId)))

    // Tournois
    suspend fun tournaments(): TournamentListResponse = request("GET", "/tournaments")
    suspend fun createTournament(name: String, initialMs: Int, incrementMs: Int, maxPlayers: Int): TournamentEnvelope =
        request("POST", "/tournaments", body = JsonBody.of(TournamentRequest(name, initialMs, incrementMs, maxPlayers)))
    suspend fun tournament(id: String): TournamentEnvelope = request("GET", "/tournaments/$id")
    suspend fun joinTournament(id: String): TournamentEnvelope = request("POST", "/tournaments/$id/join")
    suspend fun startTournament(id: String): TournamentEnvelope = request("POST", "/tournaments/$id/start")
    suspend fun leaveTournament(id: String): OkResponse = request("POST", "/tournaments/$id/leave")
}
