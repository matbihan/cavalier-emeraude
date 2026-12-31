import ChessCore
import SwiftUI

struct PlayView: View {
    @Environment(AppModel.self) private var model
    @State private var selectedOpponent: Opponent?
    @State private var showLocalSetup = false

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                OnlinePlaySection()

                VStack(alignment: .leading, spacing: 12) {
                    SectionTitle("Contre l'ordinateur")
                    Text("Dix adversaires propulsés par Stockfish, du débutant au niveau moteur. Fonctionne hors connexion.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                    ForEach(Opponent.all) { opponent in
                        Button {
                            selectedOpponent = opponent
                        } label: {
                            OpponentRow(opponent: opponent)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .card()

                VStack(alignment: .leading, spacing: 12) {
                    SectionTitle("Sur le même appareil")
                    Text("Deux joueurs, un seul téléphone.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                    Button {
                        showLocalSetup = true
                    } label: {
                        Label("Partie locale", systemImage: "person.2.fill")
                    }
                    .buttonStyle(SecondaryButtonStyle())
                }
                .card()
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Jouer")
        .navigationDestination(for: PlayRoute.self) { route in
            switch route {
            case .friends: FriendsView()
            case .conversation(let friend): ConversationView(friend: friend)
            case .correspondence: CorrespondenceView()
            case .tournaments: TournamentsView()
            case .tournament(let id): TournamentView(id: id)
            }
        }
        .sheet(item: $selectedOpponent) { opponent in
            ComputerSetupSheet(opponent: opponent) { setup in
                selectedOpponent = nil
                model.start(setup)
            }
        }
        .sheet(isPresented: $showLocalSetup) {
            LocalSetupSheet { setup in
                showLocalSetup = false
                model.start(setup)
            }
        }
    }
}

private struct OpponentRow: View {
    let opponent: Opponent

    var body: some View {
        HStack(spacing: 12) {
            AvatarView(symbol: opponent.symbol, color: opponent.color, size: 44)
            VStack(alignment: .leading, spacing: 2) {
                Text(opponent.name).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                Text("Niveau \(opponent.id) · environ \(opponent.estimatedElo) Elo")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
            Spacer()
            LevelDots(level: opponent.id)
            Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.textSecondary)
        }
        .padding(.vertical, 4)
        .contentShape(Rectangle())
    }
}

private struct LevelDots: View {
    let level: Int

    var body: some View {
        HStack(spacing: 2) {
            ForEach(1...10, id: \.self) { index in
                Capsule()
                    .fill(index <= level ? Theme.gold : Theme.surfaceRaised)
                    .frame(width: 3, height: 6 + CGFloat(index))
            }
        }
        .accessibilityHidden(true)
    }
}

// MARK: - Choix de la cadence

struct TimeControlPicker: View {
    @Binding var selection: TimeControl?
    @State private var isCustom = false
    @State private var customMinutes = 20
    @State private var customIncrement = 5

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            chip(String(localized: "Sans pendule"), symbol: "infinity", isSelected: selection == nil && !isCustom) {
                isCustom = false
                selection = nil
            }
            ForEach(TimeControl.presets, id: \.category) { group in
                HStack(spacing: 8) {
                    HStack(spacing: 6) {
                        Image(systemName: group.category.symbol).frame(width: 22)
                        Text(group.category.frenchName)
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Theme.textSecondary)
                    .frame(width: 96, alignment: .leading)
                    ForEach(group.controls, id: \.self) { control in
                        chip(control.label, symbol: nil, isSelected: selection == control && !isCustom) {
                            isCustom = false
                            selection = control
                        }
                    }
                }
            }
            chip(String(localized: "Cadence personnalisée"), symbol: "slider.horizontal.3", isSelected: isCustom) {
                isCustom = true
                selection = TimeControl(minutes: customMinutes, increment: customIncrement)
            }
            if isCustom {
                Stepper("Temps : \(customMinutes) min", value: $customMinutes, in: 1...180)
                Stepper("Incrément : \(customIncrement) s", value: $customIncrement, in: 0...60)
            }
        }
        .onChange(of: customMinutes) { applyCustom() }
        .onChange(of: customIncrement) { applyCustom() }
    }

    private func applyCustom() {
        if isCustom { selection = TimeControl(minutes: customMinutes, increment: customIncrement) }
    }

    private func chip(_ title: String, symbol: String?, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if let symbol { Image(systemName: symbol) }
                Text(verbatim: title)
            }
            .font(.footnote.weight(.semibold))
            .foregroundStyle(isSelected ? Theme.onAccent : Theme.textPrimary)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(isSelected ? Theme.emerald : Theme.surfaceRaised, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

// MARK: - Préparation d'une partie contre l'ordinateur

private enum ColorChoice: String, CaseIterable, Identifiable {
    case white, random, black

    var id: String { rawValue }

    var title: LocalizedStringKey {
        switch self {
        case .white: "Blancs"
        case .random: "Aléatoire"
        case .black: "Noirs"
        }
    }

    func resolve() -> PieceColor {
        switch self {
        case .white: .white
        case .black: .black
        case .random: Bool.random() ? .white : .black
        }
    }
}

struct ComputerSetupSheet: View {
    let opponent: Opponent
    let onStart: (GameSetup) -> Void

    @Environment(AppSettings.self) private var settings
    @Environment(\.dismiss) private var dismiss
    @State private var colorChoice = ColorChoice.white
    @State private var timeControl: TimeControl?
    @State private var assists = Assists()

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: Theme.spacing) {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack(spacing: 12) {
                            AvatarView(symbol: opponent.symbol, color: opponent.color, size: 56)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(opponent.name).font(.arenaTitle).foregroundStyle(Theme.textPrimary)
                                Text("Niveau \(opponent.id) sur 10 · environ \(opponent.estimatedElo) Elo (estimation)")
                                    .font(.caption)
                                    .foregroundStyle(Theme.textSecondary)
                            }
                        }
                        Text(opponent.personality).font(.footnote).foregroundStyle(Theme.textPrimary)
                        Label(opponent.style, systemImage: "figure.fencing")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                    }
                    .card()

                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Ta couleur")
                        Picker("Ta couleur", selection: $colorChoice) {
                            ForEach(ColorChoice.allCases) { Text($0.title).tag($0) }
                        }
                        .pickerStyle(.segmented)
                    }
                    .card()

                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Cadence")
                        TimeControlPicker(selection: $timeControl)
                    }
                    .card()

                    VStack(alignment: .leading, spacing: 6) {
                        SectionTitle("Aides")
                        Toggle("Suggestion de coup", isOn: $assists.hints)
                        Toggle("Annulation du dernier coup", isOn: $assists.undo)
                        Toggle("Affichage des menaces", isOn: $assists.threats)
                        Toggle("Explication des erreurs", isOn: $assists.explanations)
                    }
                    .font(.subheadline)
                    .tint(Theme.emerald)
                    .card()
                }
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .safeAreaInset(edge: .bottom) {
                Button("Commencer la partie") {
                    onStart(.againstComputer(opponent, humanColor: colorChoice.resolve(), playerName: settings.displayName, timeControl: timeControl, assists: assists))
                }
                .buttonStyle(PrimaryButtonStyle())
                .padding(Theme.spacing)
                .background(Theme.background)
            }
            .navigationTitle("Nouvelle partie")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Annuler") { dismiss() } }
            }
            .onAppear {
                if let last = settings.lastSetup, case .ai = last.mode {
                    assists = last.assists
                    timeControl = last.timeControl
                }
            }
        }
    }
}

// MARK: - Préparation d'une partie locale

struct LocalSetupSheet: View {
    let onStart: (GameSetup) -> Void

    @Environment(AppSettings.self) private var settings
    @Environment(\.dismiss) private var dismiss
    @State private var whiteName = ""
    @State private var blackName = ""
    @State private var timeControl: TimeControl?
    @State private var autoFlip = true

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: Theme.spacing) {
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Joueurs")
                        TextField("Blancs", text: $whiteName)
                            .padding(12)
                            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        TextField("Noirs", text: $blackName)
                            .padding(12)
                            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .card()

                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Cadence")
                        TimeControlPicker(selection: $timeControl)
                    }
                    .card()

                    Toggle("Retourner l'échiquier vers le joueur au trait", isOn: $autoFlip)
                        .font(.subheadline)
                        .tint(Theme.emerald)
                        .card()
                }
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .safeAreaInset(edge: .bottom) {
                Button("Commencer la partie") {
                    let white = whiteName.trimmingCharacters(in: .whitespaces)
                    let black = blackName.trimmingCharacters(in: .whitespaces)
                    onStart(GameSetup(
                        mode: .local,
                        timeControl: timeControl,
                        whiteName: white.isEmpty ? String(localized: "Blancs") : white,
                        blackName: black.isEmpty ? String(localized: "Noirs") : black,
                        assists: .none,
                        autoFlip: autoFlip
                    ))
                }
                .buttonStyle(PrimaryButtonStyle())
                .padding(Theme.spacing)
                .background(Theme.background)
            }
            .navigationTitle("Partie locale")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Annuler") { dismiss() } }
            }
            .onAppear { whiteName = settings.displayName }
        }
    }
}
