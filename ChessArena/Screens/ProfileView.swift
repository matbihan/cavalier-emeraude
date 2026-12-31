import ChessCore
import SwiftUI

struct ProfileView: View {
    @Environment(AppSettings.self) private var settings
    @Environment(GameStore.self) private var store
    @Environment(EngagementStore.self) private var engagement
    @Environment(AppModel.self) private var model
    @State private var confirmErase = false

    var body: some View {
        @Bindable var settings = settings
        @Bindable var model = model
        let stats = store.stats
        Form {
            Group {
            Section("Profil") {
                HStack(spacing: 14) {
                    AvatarView(symbol: settings.avatarSymbol, color: Color(hex: settings.avatarColorHex), size: 56)
                    TextField("Pseudo", text: $settings.playerName)
                        .font(.arenaHeadline)
                        .textInputAutocapitalization(.words)
                        .autocorrectionDisabled()
                }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(AppSettings.avatarSymbols, id: \.self) { symbol in
                            Button {
                                settings.avatarSymbol = symbol
                            } label: {
                                Image(systemName: symbol)
                                    .frame(width: 40, height: 40)
                                    .foregroundStyle(settings.avatarSymbol == symbol ? Theme.onAccent : Theme.textPrimary)
                                    .background(settings.avatarSymbol == symbol ? Theme.emerald : Theme.surfaceRaised, in: Circle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(Text("Avatar \(symbol)"))
                        }
                    }
                }
                HStack(spacing: 10) {
                    ForEach(AppSettings.avatarColors, id: \.self) { hex in
                        Button {
                            settings.avatarColorHex = hex
                        } label: {
                            Circle()
                                .fill(Color(hex: hex))
                                .frame(width: 30, height: 30)
                                .overlay(Circle().strokeBorder(Theme.textPrimary, lineWidth: settings.avatarColorHex == hex ? 3 : 0))
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(Text("Couleur d'avatar"))
                    }
                }
            }

            AccountSection()

            Section("Progression") {
                NavigationLink {
                    AchievementsView()
                } label: {
                    HStack {
                        Label("Succès", systemImage: "rosette")
                        Spacer()
                        Text(verbatim: "\(engagement.unlockedCount) / \(Achievement.all.count)")
                            .foregroundStyle(Theme.textSecondary)
                            .monospacedDigit()
                    }
                }
            }

            NotificationSettingsSection()

            Section("Statistiques contre l'ordinateur") {
                statRow("Victoires", "\(stats.wins)")
                statRow("Défaites", "\(stats.losses)")
                statRow("Nulles", "\(stats.draws)")
                statRow("Pourcentage de victoires", stats.winRate.map { $0.formatted(.percent.precision(.fractionLength(0))) } ?? "–")
                statRow("Avec les Blancs", "\(stats.winsAsWhite) / \(stats.gamesAsWhite)")
                statRow("Avec les Noirs", "\(stats.winsAsBlack) / \(stats.gamesAsBlack)")
                NavigationLink("Statistiques détaillées") { StatsView() }
                NavigationLink("Historique des parties (\(store.games.count))") { HistoryView() }
            }

            Section("Apparence") {
                Picker("Thème", selection: $settings.appearance) {
                    ForEach(AppearanceMode.allCases) { Text($0.name).tag($0) }
                }
                VStack(alignment: .leading, spacing: 10) {
                    Text("Échiquier")
                    HStack(spacing: 10) {
                        ForEach(BoardTheme.allCases) { theme in
                            Button {
                                settings.boardTheme = theme
                            } label: {
                                VStack(spacing: 4) {
                                    BoardSwatch(theme: theme)
                                        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Theme.gold, lineWidth: settings.boardTheme == theme ? 3 : 0))
                                    Text(theme.name).font(.caption2).foregroundStyle(Theme.textSecondary)
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                VStack(alignment: .leading, spacing: 10) {
                    Text("Pièces")
                    HStack(spacing: 10) {
                        ForEach(PieceStyle.allCases) { style in
                            Button {
                                settings.pieceStyle = style
                            } label: {
                                VStack(spacing: 4) {
                                    HStack(spacing: 0) {
                                        PieceView(piece: Piece(.white, .knight), style: style).frame(width: 34, height: 34)
                                        PieceView(piece: Piece(.black, .queen), style: style).frame(width: 34, height: 34)
                                    }
                                    .padding(6)
                                    .background(settings.boardTheme.dark, in: RoundedRectangle(cornerRadius: 8))
                                    .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Theme.gold, lineWidth: settings.pieceStyle == style ? 3 : 0))
                                    Text(style.name).font(.caption2).foregroundStyle(Theme.textSecondary)
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }

            Section("Échiquier") {
                Toggle("Afficher les coups possibles", isOn: $settings.showLegalMoves)
                Toggle("Afficher les coordonnées", isOn: $settings.showCoordinates)
                Toggle("Prémouvements contre l'ordinateur", isOn: $settings.premovesEnabled)
            }

            Section("Sons et vibrations") {
                Toggle("Effets sonores", isOn: $settings.soundsEnabled)
                if settings.soundsEnabled {
                    HStack {
                        Image(systemName: "speaker.fill").foregroundStyle(Theme.textSecondary)
                        Slider(value: $settings.soundVolume, in: 0...1)
                            .accessibilityLabel(Text("Volume"))
                        Image(systemName: "speaker.wave.3.fill").foregroundStyle(Theme.textSecondary)
                    }
                }
                Toggle("Retours haptiques", isOn: $settings.hapticsEnabled)
            }

            Section("Données") {
                Button("Effacer l'historique", role: .destructive) { confirmErase = true }
                    .disabled(store.games.isEmpty)
            }

            Section("À propos") {
                if let url = ServerConfig.privacyURL {
                    Link("Politique de confidentialité", destination: url)
                }
                if let url = ServerConfig.supportURL {
                    Link("Assistance", destination: url)
                }
                NavigationLink("Licences et crédits") { LicensesView() }
                statRow("Version", Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "–")
            }
            }
            .listRowBackground(Theme.surface)
        }
        .tint(Theme.emerald)
        .scrollContentBackground(.hidden)
        .arenaBackground()
        .navigationTitle("Profil")
        .navigationDestination(for: SavedGame.self) { ReplayView(record: $0) }
        // Ouvert depuis une bannière de succès. Une feuille, et non une destination de pile :
        // mêlée aux liens de cette pile, une destination pilotée par un booléen refermait les relectures.
        .sheet(isPresented: $model.showAchievements) {
            NavigationStack {
                AchievementsView()
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Fermer") { model.showAchievements = false }
                        }
                    }
            }
            .tint(Theme.emerald)
        }
        .confirmationDialog("Effacer définitivement toutes les parties enregistrées ?", isPresented: $confirmErase, titleVisibility: .visible) {
            Button("Effacer l'historique", role: .destructive) { store.deleteAll() }
            Button("Annuler", role: .cancel) {}
        } message: {
            if model.sync.isLinked {
                Text("Elles seront aussi effacées de ton compte et de tes autres appareils.")
            }
        }
    }

    private func statRow(_ title: LocalizedStringKey, _ value: String) -> some View {
        HStack {
            Text(title)
            Spacer()
            Text(verbatim: value).foregroundStyle(Theme.textSecondary).monospacedDigit()
        }
    }
}

private struct BoardSwatch: View {
    let theme: BoardTheme

    var body: some View {
        Grid(horizontalSpacing: 0, verticalSpacing: 0) {
            ForEach(0..<2, id: \.self) { row in
                GridRow {
                    ForEach(0..<2, id: \.self) { column in
                        Rectangle().fill((row + column) % 2 == 0 ? theme.light : theme.dark).frame(width: 26, height: 26)
                    }
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 8))
    }
}

struct LicensesView: View {
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.spacing) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Stockfish 17.1").font(.arenaHeadline)
                    Text("L'intelligence artificielle et les analyses reposent sur le moteur Stockfish, © The Stockfish developers, distribué sous licence GNU GPL version 3. Son code source, inchangé, est fourni avec celui de Cavalier Émeraude, qui est par conséquent distribué sous la même licence.")
                    Link("stockfishchess.org", destination: URL(string: "https://stockfishchess.org")!)
                    Link("Texte de la licence GPL-3.0", destination: URL(string: "https://www.gnu.org/licenses/gpl-3.0.html")!)
                    if let url = ServerConfig.sourceURL {
                        Link("Code source de Cavalier Émeraude", destination: url)
                    }
                }
                .card()
                VStack(alignment: .leading, spacing: 8) {
                    Text("Pièces, sons et identité visuelle").font(.arenaHeadline)
                    Text("Les jeux de pièces « Arena » et « Duo », les effets sonores (synthétisés par l'application) et l'identité visuelle sont des créations originales de Cavalier Émeraude. Le jeu « Glyphes » utilise les symboles d'échecs Unicode de la police système.")
                }
                .card()
            }
            .font(.footnote)
            .foregroundStyle(Theme.textPrimary)
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Licences et crédits")
        .navigationBarTitleDisplayMode(.inline)
    }
}
