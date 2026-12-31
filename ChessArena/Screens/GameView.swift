import ChessCore
import SwiftUI

/// Écran de partie : joueurs, pendules, échiquier, historique des coups et actions.
struct GameView: View {
    let session: GameSession

    @Environment(AppModel.self) private var model
    @Environment(AppSettings.self) private var settings
    @State private var confirmResign = false
    @State private var confirmDraw = false
    @State private var replay: SavedGame?

    private var isAgainstComputer: Bool { session.setup.opponent != nil }

    var body: some View {
        @Bindable var session = session
        VStack(spacing: 10) {
            header
            PlayerStrip(session: session, color: session.bottomColor.opposite)
            if let message = session.opponentMessage, isAgainstComputer {
                OpponentBubble(text: message)
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
            BoardView(
                position: session.displayedPosition,
                bottomColor: session.bottomColor,
                lastMove: session.displayedMove?.move,
                interactiveColor: session.interactiveColor,
                premoveColor: session.premoveColor,
                premove: session.premove,
                hint: session.isLive ? session.hint : nil,
                threatened: session.threatenedSquares,
                onMove: { session.humanPlay($0) },
                onPremove: { session.setPremove($0) },
                onSelect: { model.feedback.selection() }
            )
            PlayerStrip(session: session, color: session.bottomColor)
            if let feedback = session.moveFeedback, session.isLive {
                FeedbackCard(feedback: feedback)
                    .transition(.opacity)
            }
            MoveListView(moves: session.game.moves, firstMoveNumber: session.game.initialPosition.fullmoveNumber, currentPly: session.displayedPly) { ply in
                session.viewedPly = ply == session.game.moves.count ? nil : ply
            }
            Spacer(minLength: 0)
            if let reason = session.game.claimableDraw, session.interactiveColor != nil {
                Button {
                    session.claimDraw()
                } label: {
                    Label(reason == .threefoldRepetition ? "Réclamer la nulle (triple répétition)" : "Réclamer la nulle (50 coups)", systemImage: "equal.circle")
                }
                .buttonStyle(SecondaryButtonStyle())
            }
            actionBar
        }
        .padding(.horizontal, 12)
        .padding(.bottom, 8)
        .arenaBackground()
        .animation(Theme.quick, value: session.opponentMessage)
        .animation(Theme.quick, value: session.moveFeedback)
        .confirmationDialog(resignTitle, isPresented: $confirmResign, titleVisibility: .visible) {
            Button("Abandonner", role: .destructive) {
                session.resign(isAgainstComputer ? session.setup.humanColor : session.game.sideToMove)
            }
            Button("Continuer la partie", role: .cancel) {}
        }
        .confirmationDialog("Les deux joueurs acceptent-ils la nulle ?", isPresented: $confirmDraw, titleVisibility: .visible) {
            Button("Oui, partie nulle") { session.agreeToDraw() }
            Button("Non, continuer", role: .cancel) {}
        }
        .sheet(isPresented: $session.showResult) {
            if let outcome = session.game.outcome {
                GameResultSheet(
                    outcome: outcome,
                    setup: session.setup,
                    onRematch: { model.start(session.setup.rematch) },
                    onReview: {
                        session.showResult = false
                        replay = model.store.games.first { $0.id == session.id }
                    },
                    onClose: { model.closeGame() }
                )
                .presentationDetents([.height(340)])
                .presentationBackground(Theme.surface)
            }
        }
        .sheet(item: $replay) { record in
            NavigationStack { ReplayView(record: record) }
                .environment(settings)
        }
    }

    private var resignTitle: String {
        if isAgainstComputer { return String(localized: "Abandonner la partie ?") }
        return String(localized: "Les \(session.game.sideToMove.frenchName) abandonnent ?")
    }

    private var header: some View {
        HStack {
            Button {
                model.closeGame()
            } label: {
                Image(systemName: "chevron.down")
                    .font(.headline)
                    .frame(width: 44, height: 44)
                    .background(Theme.surfaceRaised, in: Circle())
            }
            .accessibilityLabel(Text("Fermer la partie"))
            Spacer()
            VStack(spacing: 2) {
                Text(isAgainstComputer ? "Contre l'ordinateur" : "Partie locale")
                    .font(.arenaHeadline)
                Text(session.setup.timeControl.displayLabel)
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
            Spacer()
            Color.clear.frame(width: 44, height: 44)
        }
        .foregroundStyle(Theme.textPrimary)
    }

    @ViewBuilder
    private var actionBar: some View {
        if session.game.isOver {
            HStack(spacing: 10) {
                Button("Résultat") { session.showResult = true }
                    .buttonStyle(SecondaryButtonStyle())
                Button("Revanche") { model.start(session.setup.rematch) }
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
            HStack(spacing: 8) {
                ActionButton(title: "Annuler", symbol: "arrow.uturn.backward", isEnabled: session.canUndo) {
                    session.undo()
                }
                if isAgainstComputer, session.setup.assists.hints {
                    ActionButton(title: "Indice", symbol: "lightbulb.fill", isEnabled: session.canUseHint && !session.isLoadingHint, isBusy: session.isLoadingHint) {
                        Task { await session.requestHint() }
                    }
                }
                if session.canShowThreats {
                    ActionButton(title: "Menaces", symbol: "exclamationmark.shield.fill", isEnabled: true, isOn: session.showThreats) {
                        session.showThreats.toggle()
                    }
                }
                ActionButton(title: "Nulle", symbol: "equal", isEnabled: session.interactiveColor != nil) {
                    if isAgainstComputer {
                        Task { await session.offerDrawToComputer() }
                    } else {
                        confirmDraw = true
                    }
                }
                ActionButton(title: "Abandon", symbol: "flag.fill", isEnabled: true) {
                    confirmResign = true
                }
            }
        }
    }
}

// MARK: - Sous-vues

private struct ActionButton: View {
    let title: LocalizedStringKey
    let symbol: String
    let isEnabled: Bool
    var isOn = false
    var isBusy = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 4) {
                if isBusy {
                    ProgressView().frame(height: 20)
                } else {
                    Image(systemName: symbol).font(.system(size: 17, weight: .semibold)).frame(height: 20)
                }
                Text(title).font(.caption2.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.8)
            }
            .foregroundStyle(isOn ? Theme.onAccent : Theme.textPrimary)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(isOn ? Theme.emerald : Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radiusSmall, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!isEnabled)
        .opacity(isEnabled ? 1 : 0.4)
    }
}

private struct OpponentBubble: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.footnote)
            .foregroundStyle(Theme.textPrimary)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radiusSmall, style: .continuous))
    }
}

/// Bandeau d'un joueur : avatar, nom, pièces capturées, avantage matériel et pendule.
private struct PlayerStrip: View {
    let session: GameSession
    let color: PieceColor

    @Environment(AppSettings.self) private var settings

    private var isComputer: Bool {
        session.setup.opponent != nil && color != session.setup.humanColor
    }

    var body: some View {
        let position = session.displayedPosition
        let advantage = position.material(of: color) - position.material(of: color.opposite)
        let captured = session.game.capturedPieces(of: color.opposite, upToPly: session.displayedPly)
        let isTurn = !session.game.isOver && session.game.sideToMove == color

        HStack(spacing: 10) {
            if isComputer, let opponent = session.setup.opponent {
                AvatarView(symbol: opponent.symbol, color: opponent.color, size: 38)
            } else if session.setup.opponent != nil {
                AvatarView(symbol: settings.avatarSymbol, color: Color(hex: settings.avatarColorHex), size: 38)
            } else {
                AvatarView(symbol: "person.fill", color: color == .white ? Color(hex: 0x9AA3BF) : Color(hex: 0x3D4C7D), size: 38)
            }
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(session.setup.name(of: color))
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.textPrimary)
                        .lineLimit(1)
                    if isComputer, session.isThinking {
                        ProgressView().controlSize(.mini)
                            .accessibilityLabel(Text("L'ordinateur réfléchit"))
                    }
                }
                HStack(spacing: 1) {
                    ForEach(Array(captured.enumerated()), id: \.offset) { _, kind in
                        PieceView(piece: Piece(color.opposite, kind), style: settings.pieceStyle)
                            .frame(width: 15, height: 15)
                    }
                    if advantage > 0 {
                        Text("+\(advantage)")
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
            if let remaining = session.remaining(color) {
                ClockLabel(seconds: remaining, isActive: isTurn)
            } else if isTurn {
                Text("Au trait")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Theme.onAccent)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Theme.emerald, in: Capsule())
            }
        }
        .padding(.horizontal, 4)
    }
}

struct ClockLabel: View {
    let seconds: Double
    let isActive: Bool

    static func format(_ seconds: Double) -> String {
        if seconds < 20 {
            let tenths = Int((seconds * 10).rounded(.down))
            return String(format: "%d:%02d.%d", tenths / 600, (tenths / 10) % 60, tenths % 10)
        }
        let whole = Int(seconds.rounded(.up))
        if whole >= 86_400 { return TimeControl.delayLabel(seconds: Double(whole)) }
        if whole >= 3600 { return String(format: "%d:%02d:%02d", whole / 3600, (whole / 60) % 60, whole % 60) }
        return String(format: "%d:%02d", whole / 60, whole % 60)
    }

    var body: some View {
        let isLow = seconds < 20
        Text(Self.format(seconds))
            .font(.arenaNumber)
            .foregroundStyle(isActive ? Theme.onAccent : Theme.textPrimary)
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(isActive ? (isLow ? Theme.danger : Theme.emerald) : Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .accessibilityLabel(Text("Temps restant \(Self.format(seconds))"))
    }
}

struct FeedbackCard: View {
    let feedback: MoveFeedback

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: feedback.grade.symbol)
                .foregroundStyle(feedback.grade.color)
                .font(.headline)
            VStack(alignment: .leading, spacing: 3) {
                Text(feedback.title)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(feedback.grade.color)
                Text(feedback.message)
                    .font(.footnote)
                    .foregroundStyle(Theme.textPrimary)
                if feedback.bestSAN != nil, feedback.bestLine.count > 1 {
                    Text("Variante de Stockfish (profondeur \(feedback.depth)) : \(feedback.bestLine.joined(separator: " "))")
                        .font(.caption)
                        .foregroundStyle(Theme.textSecondary)
                }
            }
        }
        .card(padding: 10)
    }
}

/// Historique des coups, défilant horizontalement ; toucher un coup affiche la position correspondante.
struct MoveListView: View {
    let moves: [PlayedMove]
    let firstMoveNumber: Int
    let currentPly: Int
    let onSelect: (Int) -> Void

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    if moves.isEmpty {
                        Text("Aucun coup joué")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                            .padding(.vertical, 7)
                    }
                    ForEach(Array(moves.enumerated()), id: \.offset) { index, played in
                        let ply = index + 1
                        if played.piece.color == .white || index == 0 {
                            Text(verbatim: "\(firstMoveNumber + index / 2).\(played.piece.color == .black ? ".." : "")")
                                .font(.footnote.monospacedDigit())
                                .foregroundStyle(Theme.textSecondary)
                                .padding(.leading, 4)
                        }
                        Button {
                            onSelect(ply)
                        } label: {
                            Text(verbatim: frenchSAN(played.san))
                                .font(.footnote.weight(.semibold))
                                .foregroundStyle(ply == currentPly ? Theme.onAccent : Theme.textPrimary)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 6)
                                .background(ply == currentPly ? Theme.gold : Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                        .buttonStyle(.plain)
                        .id(ply)
                    }
                }
                .padding(.horizontal, 2)
            }
            .frame(height: 34)
            .onChange(of: currentPly, initial: true) {
                withAnimation(Theme.quick) { proxy.scrollTo(currentPly, anchor: .trailing) }
            }
        }
    }
}

struct GameResultSheet: View {
    let outcome: GameOutcome
    let setup: GameSetup
    let onRematch: () -> Void
    let onReview: () -> Void
    let onClose: () -> Void

    private var headline: String {
        guard setup.opponent != nil else { return outcome.title }
        switch outcome.winner {
        case .none: return String(localized: "Partie nulle")
        case .some(setup.humanColor): return String(localized: "Victoire !")
        case .some: return String(localized: "Défaite")
        }
    }

    private var symbol: String {
        guard let winner = outcome.winner else { return "equal.circle.fill" }
        if setup.opponent != nil, winner != setup.humanColor { return "flag.fill" }
        return "trophy.fill"
    }

    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: symbol)
                .font(.system(size: 40))
                .foregroundStyle(Theme.gold)
                .padding(.top, 8)
            Text(headline).font(.arenaTitle).foregroundStyle(Theme.textPrimary)
            Text(headline == outcome.title ? outcome.reasonText.prefix(1).uppercased() + outcome.reasonText.dropFirst() : "\(outcome.title) \(outcome.reasonText)")
                .font(.subheadline)
                .foregroundStyle(Theme.textSecondary)
                .multilineTextAlignment(.center)
            Button("Revanche", action: onRematch).buttonStyle(PrimaryButtonStyle())
            HStack(spacing: 10) {
                Button("Revoir la partie", action: onReview).buttonStyle(SecondaryButtonStyle())
                Button("Fermer", action: onClose).buttonStyle(SecondaryButtonStyle())
            }
        }
        .padding(Theme.spacing)
    }
}
