package fr.matthieu_lebihan.echecs.network

import kotlinx.serialization.Serializable

// Données échangées avec l'API. Les noms de champs sont ceux du serveur.

@Serializable
data class RatingInfo(
    val rating: Int,
    val deviation: Int,
    val provisional: Boolean,
    val games: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
) {
    /** « 1500? » tant que le classement est provisoire. */
    val label: String get() = "$rating${if (provisional) "?" else ""}"
}

@Serializable
data class RemoteUser(
    val id: String,
    val username: String,
    val avatar: String,
    val ratings: Map<String, RatingInfo> = emptyMap(),
    val email: String? = null,
    /** Absent sur les profils publics. */
    val emailVerified: Boolean? = null,
    /** Faux pour un compte ouvert avec Google ou Apple qui n'a jamais choisi de mot de passe. */
    val hasPassword: Boolean? = null,
)

@Serializable
data class HealthResponse(
    val status: String,
    val longPollSeconds: Int? = null,
    /** Le serveur sait-il envoyer des e-mails (vérification d'adresse, mot de passe oublié) ? */
    val email: Boolean? = null,
    val google: Boolean? = null,
    val apple: Boolean? = null,
    /** Le serveur sait-il envoyer des notifications distantes, par plate-forme ? Absent sur un serveur plus ancien. */
    val push: PushSupport? = null,
    /** Le serveur sait-il garder la progression du joueur ? Absent sur un serveur plus ancien. */
    val progress: Boolean? = null,
    /** Le serveur sait-il fermer les autres sessions du compte ? Absent sur un serveur plus ancien. */
    val sessions: Boolean? = null,
)

@Serializable
data class PushSupport(
    val ios: Boolean = false,
    val android: Boolean = false,
    /** Clé publique du serveur (VAPID, base64url), nécessaire pour s'abonner sur Android. */
    val webPushKey: String? = null,
)

/** `PUT /me/devices` : appareil à prévenir. `families` liste les familles de notifications activées. */
@Serializable
data class DeviceRequest(
    /** Adresse de l'abonnement Web Push. */
    val token: String,
    val keys: DeviceKeys,
    val families: List<String>,
    val platform: String = "android",
    /** Seulement utile à iOS ; le serveur l'ignore pour Android. */
    val environment: String = "production",
)

/** Clés de l'abonnement, en base64url : elles servent au serveur à chiffrer pour cet appareil. */
@Serializable
data class DeviceKeys(val p256dh: String, val auth: String)

/** `DELETE /me/devices`. */
@Serializable
data class DeviceTokenBody(val token: String)

@Serializable
data class RatingHistory(val category: String, val initialRating: Int, val points: List<Point>) {
    @Serializable
    data class Point(
        /** Nombre de parties classées jouées dans la cadence, celle-ci comprise. */
        val games: Int,
        val rating: Int,
        /** Millisecondes depuis 1970. */
        val at: Long,
    )
}

@Serializable
data class AuthResponse(
    val token: String,
    val user: RemoteUser,
    /** Présent après une connexion avec Google ou Apple : vrai si le compte vient d'être créé. */
    val created: Boolean? = null,
)

@Serializable
data class MeResponse(val user: RemoteUser, val activeGameId: String? = null)

@Serializable
data class UserEnvelope(val user: RemoteUser)

@Serializable
data class OkResponse(val ok: Boolean)

@Serializable
data class RemotePlayer(
    val id: String,
    val username: String,
    val avatar: String,
    val rating: Int,
    val ratingAfter: Int? = null,
)

@Serializable
data class RemoteGame(
    val id: String,
    val white: RemotePlayer,
    val black: RemotePlayer,
    /** « w » ou « b ». */
    val you: String? = null,
    val initialMs: Int,
    val incrementMs: Int,
    /** Délai par coup d'une partie par correspondance, en jours ; absent pour une partie à la pendule. */
    val daysPerMove: Int? = null,
    val category: String,
    val rated: Boolean,
    /** « active », « finished » ou « aborted ». */
    val status: String,
    val result: String? = null,
    val reason: String? = null,
    val moves: List<String>,
    val whiteMs: Long,
    val blackMs: Long,
    val running: String? = null,
    val startDeadlineMs: Long? = null,
    val drawOfferBy: String? = null,
    val rematchOfferBy: String? = null,
    val nextGameId: String? = null,
    /** Tournoi auquel appartient la partie, le cas échéant. */
    val tournamentId: String? = null,
    val opponentOnline: Boolean = false,
    val version: Int,
    val createdAt: Long,
) {
    val isActive: Boolean get() = status == "active"
    val isMyTurn: Boolean get() = isActive && running == you
    val opponent: RemotePlayer get() = if (you == "b") white else black

    /** Temps laissé au camp qui a le trait. */
    val runningMs: Long get() = if (running == "b") blackMs else whiteMs
}

@Serializable
data class GameEnvelope(val game: RemoteGame)

@Serializable
data class SeekStatus(val status: String, val gameId: String? = null)

@Serializable
data class RemoteInvitation(
    val code: String,
    val creator: Creator,
    val initialMs: Int,
    val incrementMs: Int,
    val creatorColor: String,
    val gameId: String? = null,
    val expired: Boolean = false,
) {
    @Serializable
    data class Creator(val id: String, val username: String, val avatar: String)
}

@Serializable
data class InvitationEnvelope(val invitation: RemoteInvitation)

@Serializable
data class LeaderboardEntry(
    val rank: Int,
    val userId: String,
    val username: String,
    val avatar: String,
    val rating: Int,
    val provisional: Boolean,
    val games: Int,
)

@Serializable
data class LeaderboardResponse(val category: String, val entries: List<LeaderboardEntry>, val me: LeaderboardEntry? = null)

@Serializable
data class SocialUser(
    val id: String,
    val username: String,
    val avatar: String,
    val online: Boolean? = null,
    val unread: Int? = null,
    /** « none », « friend », « incoming » ou « outgoing » (résultats de recherche). */
    val relation: String? = null,
)

@Serializable
data class FriendsResponse(val friends: List<SocialUser>, val incoming: List<SocialUser>, val outgoing: List<SocialUser>)

@Serializable
data class UserSearchResponse(val users: List<SocialUser>)

@Serializable
data class RelationResponse(val relation: String)

@Serializable
data class ChatMessage(val id: String, val mine: Boolean, val body: String, val createdAt: Long, val read: Boolean)

@Serializable
data class ConversationResponse(val friend: SocialUser, val messages: List<ChatMessage>)

@Serializable
data class RemoteChallenge(
    val id: String,
    val from: SocialUser,
    val to: SocialUser,
    val initialMs: Int,
    val incrementMs: Int,
    /** « pending », « accepted », « declined » ou « expired ». */
    val status: String,
    val gameId: String? = null,
    val expiresAt: Long,
)

@Serializable
data class ChallengeEnvelope(val challenge: RemoteChallenge)

@Serializable
data class InboxResponse(
    val requests: List<SocialUser>,
    val unread: List<Thread>,
    val challenges: List<RemoteChallenge>,
    val activeGameId: String? = null,
    /** Ce qui attend le joueur par correspondance. Absent sur un serveur qui ne connaît pas ces parties. */
    val correspondence: CorrespondenceWaiting? = null,
) {
    @Serializable
    data class Thread(val from: SocialUser, val count: Int, val preview: String, val latestAt: Long)
}

/** Parties par correspondance où le joueur a le trait, et propositions reçues. */
@Serializable
data class CorrespondenceWaiting(val yourTurn: Int, val received: Int)

@Serializable
data class CorrespondenceProposal(val id: String, val from: SocialUser, val to: SocialUser, val daysPerMove: Int, val expiresAt: Long)

@Serializable
data class CorrespondenceProposalEnvelope(val proposal: CorrespondenceProposal)

@Serializable
data class CorrespondenceAccepted(val gameId: String)

@Serializable
data class CorrespondenceList(
    val games: List<RemoteGame>,
    val received: List<CorrespondenceProposal>,
    val sent: List<CorrespondenceProposal>,
) {
    /** Parties où le joueur a le trait, la plus pressée d'abord. */
    val myTurn: List<RemoteGame> get() = games.filter { it.isMyTurn }.sortedBy { it.runningMs }
    val theirTurn: List<RemoteGame> get() = games.filter { it.isActive && !it.isMyTurn }.sortedBy { it.runningMs }

    /** Dernières parties terminées ou annulées, dans l'ordre du serveur (la plus récente d'abord). */
    val finished: List<RemoteGame> get() = games.filter { !it.isActive }
}

@Serializable
data class RemoteTournament(
    val id: String,
    val name: String,
    val organizer: Player,
    val initialMs: Int,
    val incrementMs: Int,
    val maxPlayers: Int,
    val playerCount: Int,
    /** « open », « running » ou « finished ». */
    val status: String,
    val round: Int,
    val rounds: Int,
    val joined: Boolean,
    val isOrganizer: Boolean,
    val standings: List<Standing>? = null,
    val schedule: List<Round>? = null,
    val myGameId: String? = null,
) {
    @Serializable
    data class Player(val id: String, val username: String, val avatar: String? = null)

    @Serializable
    data class Standing(val user: Player, val points: Double, val played: Int, val tieBreak: Double, val rank: Int)

    @Serializable
    data class Pairing(
        val board: Int,
        val white: Player? = null,
        val black: Player? = null,
        /** « 1-0 », « 0-1 », « 1/2-1/2 », « bye », « 0-0 » ou nul tant que la partie se joue. */
        val result: String? = null,
        val gameId: String? = null,
    )

    @Serializable
    data class Round(val round: Int, val pairings: List<Pairing>)
}

@Serializable
data class TournamentListResponse(val open: List<RemoteTournament>, val mine: List<RemoteTournament>)

@Serializable
data class TournamentEnvelope(val tournament: RemoteTournament)

// Corps des requêtes

@Serializable data class RegisterRequest(val email: String, val username: String, val password: String)
@Serializable data class LoginRequest(val email: String, val password: String)
@Serializable data class ProfileUpdateRequest(val username: String? = null, val avatar: String? = null)
@Serializable data class PasswordRequest(val password: String)
@Serializable data class GoogleSignInRequest(val idToken: String, val nonce: String)
@Serializable data class EmailRequest(val email: String)
@Serializable data class CodeRequest(val code: String)
@Serializable data class PasswordResetRequest(val email: String, val code: String, val password: String)
@Serializable data class TimeControlRequest(val initialMs: Int, val incrementMs: Int, val color: String? = null)
@Serializable data class MoveRequest(val uci: String, val ply: Int)
@Serializable data class CorrespondenceProposalBody(val userId: String, val daysPerMove: Int)
@Serializable data class UserIdBody(val userId: String)
@Serializable data class MessageBody(val body: String)
@Serializable data class ReportBody(val userId: String, val reason: String, val details: String? = null, val gameId: String? = null)
@Serializable data class TournamentRequest(val name: String, val initialMs: Int, val incrementMs: Int, val maxPlayers: Int)
