import ChessCore
import SwiftUI

/// Écran d'une partie en ligne : même échiquier que hors ligne, état dicté par le serveur.
struct OnlineGameView: View {
    let session: OnlineGameSession

    @Environment(AppModel.self) private var model
    @Environment(AppSettings.self) private var settings
    @State private var confirmResign = false
    @State private var replay: SavedGame?

    var body: some View {
        @Bindable var session = session
        VStack(spacing: 10) {
            header
            if let failure = session.failure {
                unavailable(failure)
            } else if session.remote == nil {
                Spacer()
                ProgressView("Chargement de la partie…")
                    .foregroundStyle(Theme.textSecondary)
                Spacer()
            } else {
                board
            }
        }
        .padding(.horizontal, 12)
        .padding(.bottom, 8)
        .arenaBackground()
        .animation(Theme.quick, value: session.connection)
        .animation(Theme.quick, value: session.notice)
        .animation(Theme.quick, value: session.drawOfferedToMe)
        .confirmationDialog(session.canAbort ? "Annuler la partie ?" : "Abandonner la partie ?", isPresented: $confirmResign, titleVisibility: .visible) {
            Button(session.canAbort ? "Annuler la partie" : "Abandonner", role: .destructive) {
                Task { await session.resign() }
            }
            Button("Continuer la partie", role: .cancel) {}
        } message: {
            Text(session.canAbort ? "Aucun coup n'a été échangé : le classement ne changera pas." : "L'abandon compte comme une défaite.")
        }
        .sheet(isPresented: $session.showResult) {
            OnlineResultSheet(
                session: session,
                onReview: {
                    session.showResult = false
                    replay = session.archivedRecord
                },
                onClose: { model.closeOnlineGame() }
            )
            .presentationDetents([.height(400)])
            .presentationBackground(Theme.surface)
        }
        .sheet(item: $replay) { record in
            NavigationStack { ReplayView(record: record) }
                .environment(settings)
        }
    }

    private var header: some View {
        HStack {
            Button {
                model.closeOnlineGame()
            } label: {
                Image(systemName: "chevron.down")
                    .font(.headline)
                    .frame(width: 44, height: 44)
                    .background(Theme.surfaceRaised, in: Circle())
            }
            .accessibilityLabel(Text("Fermer la partie"))
            Spacer()
            VStack(spacing: 2) {
                Text(session.tournamentID != nil ? "Partie de tournoi" : session.remote.map { $0.rated ? "Partie classée" : "Partie amicale" } ?? "Partie en ligne")
                    .font(.arenaHeadline)
                Text(session.timeControl.displayLabel)
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
                    .opacity(session.remote == nil ? 0 : 1)
            }
            Spacer()
            Color.clear.frame(width: 44, height: 44)
        }
        .foregroundStyle(Theme.textPrimary)
    }

    private func unavailable(_ message: String) -> some View {
        VStack(spacing: 14) {
            Spacer()
            Image(systemName: "wifi.exclamationmark").font(.system(size: 40)).foregroundStyle(Theme.gold)
            Text(message)
                .font(.subheadline)
                .foregroundStyle(Theme.textPrimary)
                .multilineTextAlignment(.center)
            Button("Fermer") { model.closeOnlineGame() }
                .buttonStyle(SecondaryButtonStyle())
            Spacer()
        }
    }

    @ViewBuilder
    private var board: some View {
        OnlinePlayerStrip(session: session, color: session.myColor.opposite)
        BoardView(
            position: session.displayedPosition,
            bottomColor: session.myColor,
            lastMove: session.displayedMove?.move,
            interactiveColor: session.interactiveColor,
            premoveColor: session.premoveColor,
            premove: session.premove,
            onMove: { session.humanPlay($0) },
            onPremove: { session.setPremove($0) },
            onSelect: { model.feedback.selection() }
        )
        OnlinePlayerStrip(session: session, color: session.myColor)
        statusArea
        MoveListView(moves: session.game.moves, firstMoveNumber: 1, currentPly: session.displayedPly) { ply in
            session.viewedPly = ply == session.game.moves.count ? nil : ply
        }
        Spacer(minLength: 0)
        actionBar
    }

    @ViewBuilder
    private var statusArea: some View {
        // Sous l'échiquier, pour que les cases ne bougent pas sous le doigt quand la connexion tombe.
        if session.connection == .reconnecting, session.isActive {
            Banner(symbol: "wifi.slash", text: "Connexion perdue. Reconnexion en cours… La pendule continue de tourner.", tint: Theme.danger)
        }
        if let notice = session.notice {
            Banner(symbol: "exclamationmark.triangle.fill", text: LocalizedStringKey(notice), tint: Theme.gold)
        }
        if session.drawOfferedToMe {
            HStack(spacing: 8) {
                Label("Ton adversaire propose la nulle.", systemImage: "equal.circle.fill")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Theme.textPrimary)
                Spacer(minLength: 4)
                Button("Refuser") { Task { await session.answerDraw(accept: false) } }
                    .buttonStyle(.bordered)
                Button("Accepter") { Task { await session.answerDraw(accept: true) } }
                    .buttonStyle(.borderedProminent)
            }
            .controlSize(.small)
            .card(padding: 10)
        } else if session.drawOfferedByMe {
            Banner(symbol: "equal.circle", text: "Nulle proposée. En attente de la réponse de ton adversaire.", tint: Theme.textSecondary)
        } else if let seconds = session.startCountdown {
            Banner(
                symbol: "hourglass",
                text: session.game.sideToMove == session.myColor
                    ? (session.tournamentID != nil
                        ? "À toi de jouer ton premier coup : \(seconds) s avant de perdre par forfait."
                        : "À toi de jouer ton premier coup : \(seconds) s avant annulation.")
                    : "En attente du premier coup de ton adversaire (\(seconds) s).",
                tint: Theme.textSecondary
            )
        } else if session.isActive, session.isCorrespondence {
            Banner(
                symbol: "envelope.fill",
                text: session.game.sideToMove == session.myColor
                    ? "À toi de jouer. Tu peux fermer la partie et y revenir plus tard."
                    : "Ton adversaire a le trait. Tu peux fermer la partie : elle t'attend dans la liste.",
                tint: Theme.textSecondary
            )
        } else if session.isActive, session.remote?.opponentOnline == false {
            Banner(symbol: "person.crop.circle.badge.exclamationmark", text: "Ton adversaire semble déconnecté. Sa pendule continue de tourner.", tint: Theme.textSecondary)
        }
    }

    @ViewBuilder
    private var actionBar: some View {
        if !session.isActive {
            HStack(spacing: 10) {
                Button("Résultat") { session.showResult = true }
                    .buttonStyle(SecondaryButtonStyle())
                Button("Fermer") { model.closeOnlineGame() }
                    .buttonStyle(PrimaryButtonStyle())
            }
        } else if !session.isLive {
            Button {
                session.viewedPly = nil
            } label: {
                Label("Revenir à la position actuelle", systemImage: "forward.end.fill")
            }
            .buttonStyle(PrimaryButtonStyle())
        } else {
            HStack(spacing: 10) {
                Button {
                    Task { await session.offerDraw() }
                } label: {
                    Label("Proposer la nulle", systemImage: "equal")
                }
                .buttonStyle(SecondaryButtonStyle())
                .disabled(session.game.moves.count < 2 || session.drawOfferedByMe || session.drawOfferedToMe || session.isBusy)
                Button {
                    confirmResign = true
                } label: {
                    Label(session.canAbort ? "Annuler" : "Abandonner", systemImage: "flag.fill")
                }
                .buttonStyle(SecondaryButtonStyle())
                .disabled(session.isBusy)
            }
        }
    }
}

private struct Banner: View {
    let symbol: String
    let text: LocalizedStringKey
    let tint: Color

    var body: some View {
        Label(text, systemImage: symbol)
            .font(.footnote)
            .foregroundStyle(tint == Theme.textSecondary ? Theme.textPrimary : tint)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radiusSmall, style: .continuous))
            .transition(.opacity)
    }
}

/// Bandeau d'un joueur en ligne : avatar, pseudo, classement, pièces capturées et pendule.
private struct OnlinePlayerStrip: View {
    let session: OnlineGameSession
    let color: PieceColor

    @Environment(AppSettings.self) private var settings

    var body: some View {
        let position = session.displayedPosition
        let advantage = position.material(of: color) - position.material(of: color.opposite)
        let captured = session.game.capturedPieces(of: color.opposite, upToPly: session.displayedPly)
        let isMe = color == session.myColor
        let player = session.player(color)

        HStack(spacing: 10) {
            AvatarView(
                symbol: player?.avatar ?? "person.fill",
                color: isMe ? Color(hex: settings.avatarColorHex) : Color(hex: 0x5B6480),
                size: 38
            )
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(verbatim: player?.username ?? "…")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.textPrimary)
                        .lineLimit(1)
                    if let player, !session.isCorrespondence {
                        Text(verbatim: "\(player.rating)")
                            .font(.caption.monospacedDigit())
                            .foregroundStyle(Theme.textSecondary)
                    }
                }
                HStack(spacing: 1) {
                    ForEach(Array(captured.enumerated()), id: \.offset) { _, kind in
                        PieceView(piece: Piece(color.opposite, kind), style: settings.pieceStyle)
                            .frame(width: 15, height: 15)
                    }
                    if advantage > 0 {
                        Text(verbatim: "+\(advantage)")
                            .font(.caption.weight(.bold).monospacedDigit())
                            .foregroundStyle(Theme.gold)
                            .padding(.leading, 4)
                    }
                    if captured.isEmpty, advantage <= 0 {
                        Text(color.frenchName).font(.caption).foregroundStyle(Theme.textSecondary)
                    }
                }
                .frame(height: 16)
            }
            Spacer(minLength: 4)
            ClockLabel(seconds: session.remaining(color), isActive: session.isClockRunning(color))
        }
        .padding(.horizontal, 4)
    }
}

/// Résultat d'une partie en ligne : issue, variation de classement, revanche.
private struct OnlineResultSheet: View {
    let session: OnlineGameSession
    let onReview: () -> Void
    let onClose: () -> Void

    @Environment(AppModel.self) private var model
    @State private var showReport = false

    /// Partie de la ronde suivante, dès que le serveur l'a créée : le délai du premier coup court déjà.
    private var nextRoundGameID: String? {
        guard session.tournamentID != nil, let id = model.account.activeGameID, id != session.id else { return nil }
        return id
    }

    /// Vrai dès que l'adversaire vient d'être bloqué depuis ce panneau : plus de revanche possible.
    @State private var opponentBlocked = false

    /// Adversaire, tel que le serveur le décrit.
    private var opponent: SocialUser? {
        guard let remote = session.remote else { return nil }
        let player = session.myColor == .white ? remote.black : remote.white
        return SocialUser(id: player.id, username: player.username, avatar: player.avatar)
    }

    private var headline: LocalizedStringKey {
        switch session.myResult {
        case .win: "Victoire !"
        case .loss: "Défaite"
        case .draw: "Partie nulle"
        case nil: "Partie annulée"
        }
    }

    private var symbol: String {
        switch session.myResult {
        case .win: "trophy.fill"
        case .loss: "flag.fill"
        case .draw: "equal.circle.fill"
        case nil: "xmark.circle.fill"
        }
    }

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: symbol)
                .font(.system(size: 40))
                .foregroundStyle(Theme.gold)
                .padding(.top, 8)
            Text(headline).font(.arenaTitle).foregroundStyle(Theme.textPrimary)
            Text(verbatim: session.reasonText)
                .font(.subheadline)
                .foregroundStyle(Theme.textSecondary)
                .multilineTextAlignment(.center)
            if let change = session.ratingChange, let category = session.timeControl?.category {
                let delta = change.after - change.before
                HStack(spacing: 6) {
                    Text("Classement \(category.frenchName)")
                    Text(verbatim: "\(change.before) → \(change.after)").monospacedDigit()
                    Text(verbatim: delta >= 0 ? "+\(delta)" : "\(delta)")
                        .fontWeight(.bold)
                        .monospacedDigit()
                        .foregroundStyle(delta >= 0 ? Theme.emerald : Theme.danger)
                }
                .font(.subheadline)
                .foregroundStyle(Theme.textPrimary)
                .accessibilityElement(children: .combine)
            } else if session.remote?.rated == false, session.tournamentID == nil, session.remote?.reason != "aborted" {
                Text("Partie amicale : le classement ne change pas.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            }
            if let notice = session.notice {
                Text(verbatim: notice).font(.footnote).foregroundStyle(Theme.danger).multilineTextAlignment(.center)
            }
            if let nextRoundGameID {
                Text("La ronde suivante a commencé : ton adversaire t'attend.")
                    .font(.footnote)
                    .foregroundStyle(Theme.gold)
                    .multilineTextAlignment(.center)
                Button("Jouer la ronde suivante") { model.openOnlineGame(nextRoundGameID) }
                    .buttonStyle(PrimaryButtonStyle())
            } else if session.tournamentID != nil {
                Text("Partie de tournoi : s'il reste une ronde, elle commence quand toutes les parties sont finies.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                    .multilineTextAlignment(.center)
            } else if !opponentBlocked, !session.isCorrespondence {
                Button {
                    Task { await session.requestRematch() }
                } label: {
                    if session.rematchOfferedByMe {
                        Text("Revanche proposée, en attente…")
                    } else if session.rematchOfferedToMe {
                        Text("Accepter la revanche")
                    } else {
                        Text("Proposer une revanche")
                    }
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(session.rematchOfferedByMe || session.isBusy)
            }
            HStack(spacing: 10) {
                if session.archivedRecord != nil {
                    Button("Revoir la partie", action: onReview).buttonStyle(SecondaryButtonStyle())
                }
                Button("Fermer", action: onClose).buttonStyle(SecondaryButtonStyle())
            }
            if opponent != nil {
                Button("Signaler l'adversaire") { showReport = true }
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
            }
        }
        .padding(Theme.spacing)
        .sheet(isPresented: $showReport) {
            if let opponent {
                ReportSheet(user: opponent, gameID: session.remote?.id) { blocked in
                    if blocked { opponentBlocked = true }
                }
            }
        }
    }
}
