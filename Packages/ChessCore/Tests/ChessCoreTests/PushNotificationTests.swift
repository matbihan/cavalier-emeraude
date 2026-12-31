import Foundation
import Testing
@testable import ChessCore

@Suite struct PushPayloadTests {
    @Test(arguments: [
        ("message", PushDestination.conversation(userID: "u1")),
        ("friend_request", .friends),
        ("friend_accept", .friends),
        ("challenge", .friends),
        ("challenge_accept", .onlineGame(gameID: "g1")),
        ("your_turn", .onlineGame(gameID: "g1")),
        ("correspondence", .correspondence),
        ("correspondence_accept", .onlineGame(gameID: "g1")),
    ])
    func `chaque type ouvre son écran`(kind: String, expected: PushDestination) throws {
        let userInfo: [AnyHashable: Any] = [
            "aps": ["alert": ["title": "Ada", "body": "Salut"], "sound": "default", "thread-id": kind],
            "kind": kind, "userId": "u1", "gameId": "g1", "challengeId": "c1",
        ]
        let payload = try #require(PushPayload(userInfo: userInfo))
        #expect(payload.kind.rawValue == kind)
        #expect(payload.destination == expected)
    }

    @Test func `les données jointes sont lues telles quelles`() throws {
        let payload = try #require(PushPayload(userInfo: ["kind": "challenge", "userId": "u7", "challengeId": "c3"]))
        #expect(payload == PushPayload(kind: .challenge, userID: "u7", challengeID: "c3"))
        #expect(payload.gameID == nil)
    }

    @Test func `sans type connu, ce n'est pas une notification distante du jeu`() {
        #expect(PushPayload(userInfo: [:]) == nil)
        #expect(PushPayload(userInfo: ["aps": ["alert": "Bonjour"]]) == nil)
        #expect(PushPayload(userInfo: ["kind": "tournament_start", "userId": "u1"]) == nil)
        #expect(PushPayload(userInfo: ["kind": 3]) == nil)
    }

    @Test func `un identifiant manquant ou vide ramène à la liste d'amis`() throws {
        #expect(try #require(PushPayload(userInfo: ["kind": "message"])).destination == .friends)
        #expect(try #require(PushPayload(userInfo: ["kind": "message", "userId": ""])).destination == .friends)
        #expect(try #require(PushPayload(userInfo: ["kind": "your_turn", "userId": "u1"])).destination == .friends)
        #expect(try #require(PushPayload(userInfo: ["kind": "challenge_accept", "gameId": 12])).destination == .friends)
    }

    @Test func `chaque type appartient à une des quatre familles`() {
        #expect(PushKind.allCases.count == 8)
        #expect(PushKind.message.family == .message)
        #expect(PushKind.friendRequest.family == .friend)
        #expect(PushKind.friendAccept.family == .friend)
        #expect(PushKind.challenge.family == .challenge)
        #expect(PushKind.challengeAccept.family == .challenge)
        #expect(PushKind.correspondence.family == .challenge)
        #expect(PushKind.correspondenceAccept.family == .challenge)
        #expect(PushKind.yourTurn.family == .yourTurn)
        #expect(Set(PushKind.allCases.map(\.family)) == Set(PushFamily.allCases))
    }
}

@Suite struct PushForegroundTests {
    private let turn = PushPayload(kind: .yourTurn, userID: "u1", gameID: "g1")

    @Test(arguments: [PushKind.message, .friendRequest, .challenge, .correspondence])
    func `ce que l'application signale déjà elle-même reste muet au premier plan`(kind: PushKind) {
        let payload = PushPayload(kind: kind, userID: "u1", challengeID: "c1")
        #expect(payload.isSilenced(in: PushForegroundContext()))
        #expect(payload.isSilenced(in: PushForegroundContext(openConversationUserID: "u2", visibleOnlineGameID: "g1")))
    }

    @Test func `à toi de jouer reste muet quand la partie est à l'écran`() {
        #expect(turn.isSilenced(in: PushForegroundContext(visibleOnlineGameID: "g1")))
        #expect(!turn.isSilenced(in: PushForegroundContext(visibleOnlineGameID: "g2")))
        #expect(!turn.isSilenced(in: PushForegroundContext(openConversationUserID: "u1")))
    }

    @Test func `sans identifiant de partie, à toi de jouer s'affiche`() {
        #expect(!PushPayload(kind: .yourTurn).isSilenced(in: PushForegroundContext()))
    }

    @Test(arguments: [PushKind.friendAccept, .challengeAccept])
    func `les réponses de l'autre joueur s'affichent toujours`(kind: PushKind) {
        let payload = PushPayload(kind: kind, userID: "u1", gameID: "g1")
        #expect(!payload.isSilenced(in: PushForegroundContext(openConversationUserID: "u1", visibleOnlineGameID: "g1")))
    }
}

@Suite struct PushDeviceRegistrationTests {
    private func json(_ value: some Encodable) throws -> [String: Any] {
        try #require(try JSONSerialization.jsonObject(with: JSONEncoder().encode(value)) as? [String: Any])
    }

    @Test func `le corps de l'enregistrement suit le contrat`() throws {
        let body = try json(PushDeviceRegistration(token: "0a1b", environment: .sandbox, families: [.yourTurn, .message]))
        #expect(Set(body.keys) == ["token", "platform", "environment", "families"])
        #expect(body["token"] as? String == "0a1b")
        #expect(body["platform"] as? String == "ios")
        #expect(body["environment"] as? String == "sandbox")
        #expect(body["families"] as? [String] == ["message", "your_turn"])
    }

    @Test func `toutes les familles, dans l'ordre du contrat`() throws {
        let body = try json(PushDeviceRegistration(token: "ff", environment: .production, families: Set(PushFamily.allCases)))
        #expect(body["environment"] as? String == "production")
        #expect(body["families"] as? [String] == ["message", "friend", "challenge", "your_turn"])
    }

    @Test(arguments: [("development", PushEnvironment.sandbox), ("production", .production)])
    func `l'environnement suit le profil de signature`(value: String, expected: PushEnvironment) {
        var profile = Data([0x30, 0x82, 0xFF, 0x00])
        profile.append(Data("<dict>\n\t<key>aps-environment</key>\n\t<string>\(value)</string>\n</dict>".utf8))
        profile.append(Data([0xFE, 0x80]))
        #expect(PushEnvironment(provisioningProfile: profile) == expected)
    }

    @Test func `sans profil ou sans capacité Push, l'environnement est celui de production`() {
        #expect(PushEnvironment(provisioningProfile: nil) == .production)
        #expect(PushEnvironment(provisioningProfile: Data("<key>get-task-allow</key><true/>".utf8)) == .production)
    }

    @Test func `aucune famille : appareil enregistré mais muet`() throws {
        let body = try json(PushDeviceRegistration(token: "ff", environment: .production, families: []))
        #expect(body["families"] as? [String] == [])
    }

    @Test func `le jeton binaire devient de l'hexadécimal minuscule`() {
        #expect(PushDeviceRegistration.hexToken(Data([0x00, 0x0A, 0xFF, 0x10, 0x9C])) == "000aff109c")
        #expect(PushDeviceRegistration.hexToken(Data()) == "")
        #expect(PushDeviceRegistration.hexToken(Data(repeating: 0xAB, count: 32)).count == 64)
    }

    @Test func `la suppression n'envoie que le jeton`() throws {
        let body = try json(PushDeviceRemoval(token: "0a1b"))
        #expect(body.count == 1)
        #expect(body["token"] as? String == "0a1b")
    }
}
