import ChessCore
import SwiftUI

private extension RemoteTournament {
    var control: TimeControl { TimeControl(initialMs: initialMs, incrementMs: incrementMs) }

    var statusText: String {
        switch status {
        case "open": String(localized: "Inscriptions ouvertes · \(playerCount) / \(maxPlayers) joueurs")
        case "running": String(localized: "Ronde \(round) sur \(rounds)")
        default: String(localized: "Terminé")
        }
    }
}

/// Tournois toutes rondes : ceux où je joue et ceux ouverts aux inscriptions.
struct TournamentsView: View {
    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account

    @State private var list: TournamentListResponse?
    @State private var errorMessage: String?
    @State private var showCreate = false

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                Text("Tournois toutes rondes de 3 à 8 joueurs : chacun affronte tous les autres. Les parties ne comptent pas pour le classement.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                        .card()
                }
                if let list {
                    section("Mes tournois", list.mine, empty: "Tu ne participes à aucun tournoi.")
                    section("Ouverts aux inscriptions", list.open.filter { !$0.joined }, empty: "Aucun tournoi n'attend de joueurs. Crée le tien !")
                } else if errorMessage == nil {
                    ProgressView().padding(.top, 60)
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Tournois")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showCreate = true
                } label: {
                    Image(systemName: "plus")
                }
                .accessibilityLabel(Text("Créer un tournoi"))
            }
        }
        .sheet(isPresented: $showCreate) {
            CreateTournamentSheet { id in
                model.playPath.append(.tournament(id))
            }
        }
        .task {
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(8))
            }
        }
    }

    private func section(_ title: LocalizedStringKey, _ items: [RemoteTournament], empty: LocalizedStringKey) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle(title)
            if items.isEmpty {
                Text(empty).font(.footnote).foregroundStyle(Theme.textSecondary)
            }
            ForEach(items) { tournament in
                Button {
                    model.playPath.append(.tournament(tournament.id))
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: tournament.status == "finished" ? "trophy.fill" : "trophy")
                            .font(.title3)
                            .foregroundStyle(Theme.gold)
                            .frame(width: 32)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: tournament.name).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.textPrimary)
                            Text(verbatim: "\(tournament.control.category.frenchName) \(tournament.control.label) · \(tournament.statusText)")
                                .font(.caption)
                                .foregroundStyle(Theme.textSecondary)
                            Text("Organisé par \(tournament.organizer.username)")
                                .font(.caption)
                                .foregroundStyle(Theme.textSecondary)
                        }
                        Spacer(minLength: 8)
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.textSecondary)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
        .card()
    }

    private func load() async {
        do {
            list = try await account.request("GET", "/tournaments")
            errorMessage = nil
        } catch is CancellationError {
        } catch {
            errorMessage = describe(error)
        }
    }
}

private struct CreateTournamentSheet: View {
    let onCreated: (String) -> Void

    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var name = ""
    @State private var control = TimeControl(minutes: 5, increment: 0)
    @State private var maxPlayers = 4
    @State private var isWorking = false
    @State private var errorMessage: String?

    private var trimmedName: String { name.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: Theme.spacing) {
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Nom du tournoi")
                        TextField("Par exemple : Blitz du vendredi", text: $name)
                            .padding(12)
                            .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: Theme.radiusSmall, style: .continuous))
                        Text("De 3 à 40 caractères.").font(.caption).foregroundStyle(Theme.textSecondary)
                    }
                    .card()
                    VStack(alignment: .leading, spacing: 10) {
                        SectionTitle("Cadence")
                        OnlineTimeControlPicker(selection: $control)
                    }
                    .card()
                    VStack(alignment: .leading, spacing: 10) {
                        Stepper(value: $maxPlayers, in: 3...8) {
                            Text("Jusqu'à \(maxPlayers) joueurs").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                        }
                        Text("Tu lances le tournoi quand au moins trois joueurs sont inscrits. Avec un nombre impair, un joueur est exempt à chaque ronde et marque un point.")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                    }
                    .card()
                    if let errorMessage {
                        Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                            .font(.footnote)
                            .foregroundStyle(Theme.danger)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    Button {
                        Task { await create() }
                    } label: {
                        Label("Créer le tournoi", systemImage: "trophy.fill")
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .disabled(isWorking || trimmedName.count < 3 || trimmedName.count > 40)
                }
                .padding(Theme.spacing)
            }
            .arenaBackground()
            .navigationTitle("Nouveau tournoi")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Fermer") { dismiss() }
                }
            }
        }
    }

    private func create() async {
        isWorking = true
        defer { isWorking = false }
        do {
            let request = TournamentRequest(
                name: trimmedName, initialMs: control.initialSeconds * 1000,
                incrementMs: control.incrementSeconds * 1000, maxPlayers: maxPlayers
            )
            let envelope: TournamentEnvelope = try await account.request("POST", "/tournaments", body: request)
            dismiss()
            onCreated(envelope.tournament.id)
        } catch {
            errorMessage = describe(error)
        }
    }
}

/// Un tournoi : inscription, classement, rondes. L'écran interroge le serveur, ce qui fait aussi avancer les rondes.
struct TournamentView: View {
    let id: String

    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account
    @Environment(\.dismiss) private var dismiss

    @State private var tournament: RemoteTournament?
    @State private var errorMessage: String?
    @State private var isWorking = false
    @State private var isGone = false
    /// Parties déjà ouvertes automatiquement, pour ne pas rouvrir une partie que le joueur a fermée.
    @State private var openedGames: Set<String> = []

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                        .font(.footnote)
                        .foregroundStyle(Theme.danger)
                        .card()
                }
                if isGone {
                    Text("Ce tournoi n'existe plus : son organisateur l'a annulé.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.textSecondary)
                        .card()
                } else if let tournament {
                    header(tournament)
                    if tournament.status == "open" {
                        registration(tournament)
                    } else {
                        if let gameID = tournament.myGameId { myGame(gameID) }
                        standings(tournament)
                        ForEach(tournament.schedule ?? []) { round(tournament, $0) }
                    }
                } else if errorMessage == nil {
                    ProgressView().padding(.top, 60)
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle(Text(verbatim: tournament?.name ?? ""))
        .navigationBarTitleDisplayMode(.inline)
        .task {
            while !Task.isCancelled, !isGone {
                await load()
                try? await Task.sleep(for: .seconds(tournament?.status == "finished" ? 30 : 4))
            }
        }
    }

    private func header(_ tournament: RemoteTournament) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "trophy.fill").font(.title).foregroundStyle(Theme.gold)
            VStack(alignment: .leading, spacing: 3) {
                Text(verbatim: "\(tournament.control.category.frenchName) \(tournament.control.label) · toutes rondes")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(Theme.textPrimary)
                Text(verbatim: tournament.statusText).font(.footnote).foregroundStyle(Theme.textSecondary)
                Text("Organisé par \(tournament.organizer.username)").font(.footnote).foregroundStyle(Theme.textSecondary)
            }
        }
        .card()
    }

    private func registration(_ tournament: RemoteTournament) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle("Inscrits")
            ForEach(tournament.standings ?? []) { standing in
                HStack(spacing: 10) {
                    AvatarView(symbol: standing.user.avatar ?? "person.fill", color: Color(hex: 0x5B6480), size: 32)
                    Text(verbatim: standing.user.username).font(.subheadline).foregroundStyle(Theme.textPrimary)
                    if standing.user.id == tournament.organizer.id {
                        Text("Organisateur").font(.caption).foregroundStyle(Theme.gold)
                    }
                }
            }
            if tournament.isOrganizer {
                Button {
                    Task { await act("start") }
                } label: {
                    Label("Lancer le tournoi", systemImage: "play.fill")
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(isWorking || tournament.playerCount < 3)
                if tournament.playerCount < 3 {
                    Text("Il faut au moins 3 joueurs pour lancer le tournoi.")
                        .font(.footnote)
                        .foregroundStyle(Theme.textSecondary)
                }
                Button("Annuler le tournoi", role: .destructive) { Task { await leave() } }
                    .buttonStyle(SecondaryButtonStyle())
                    .disabled(isWorking)
            } else if tournament.joined {
                Text("Tu es inscrit. Garde l'application ouverte : la première ronde démarre dès que l'organisateur lance le tournoi.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                Button("Me désinscrire") { Task { await leave() } }
                    .buttonStyle(SecondaryButtonStyle())
                    .disabled(isWorking)
            } else {
                Button {
                    Task { await act("join") }
                } label: {
                    Label("M'inscrire", systemImage: "person.badge.plus")
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(isWorking || tournament.playerCount >= tournament.maxPlayers)
            }
        }
        .card()
    }

    private func myGame(_ gameID: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Ta partie de cette ronde est en cours. Joue ton premier coup dans la minute, sinon tu perds par forfait.")
                .font(.footnote)
                .foregroundStyle(Theme.textSecondary)
            Button {
                model.openOnlineGame(gameID)
            } label: {
                Label("Rejoindre ma partie", systemImage: "play.fill")
            }
            .buttonStyle(PrimaryButtonStyle())
        }
        .card()
    }

    private func standings(_ tournament: RemoteTournament) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(tournament.status == "finished" ? "Classement final" : "Classement")
            HStack {
                Text("Joueur")
                Spacer()
                Text("Parties").frame(width: 56, alignment: .trailing)
                Text("Dép.").frame(width: 44, alignment: .trailing)
                Text("Points").frame(width: 52, alignment: .trailing)
            }
            .font(.caption)
            .foregroundStyle(Theme.textSecondary)
            ForEach(tournament.standings ?? []) { standing in
                HStack(spacing: 8) {
                    Text(verbatim: "\(standing.rank)")
                        .font(.subheadline.weight(.bold).monospacedDigit())
                        .foregroundStyle(standing.rank == 1 && tournament.status == "finished" ? Theme.gold : Theme.textSecondary)
                        .frame(width: 20, alignment: .leading)
                    Text(verbatim: standing.user.username)
                        .font(.subheadline.weight(standing.user.id == account.user?.id ? .bold : .regular))
                        .foregroundStyle(Theme.textPrimary)
                        .lineLimit(1)
                    Spacer()
                    Text(verbatim: "\(standing.played)").frame(width: 56, alignment: .trailing)
                    Text(verbatim: points(standing.tieBreak)).frame(width: 44, alignment: .trailing)
                    Text(verbatim: points(standing.points)).fontWeight(.bold).frame(width: 52, alignment: .trailing)
                }
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(Theme.textPrimary)
                .accessibilityElement(children: .combine)
            }
            Text("Dép. : départage Sonneborn-Berger. Victoire 1 point, nulle ½, exempt 1 point.")
                .font(.caption)
                .foregroundStyle(Theme.textSecondary)
        }
        .card()
    }

    private func round(_ tournament: RemoteTournament, _ round: RemoteTournament.Round) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("Ronde \(round.round)")
            ForEach(round.pairings) { pairing in
                HStack {
                    if let white = pairing.white, let black = pairing.black {
                        Text(verbatim: "\(white.username) – \(black.username)")
                            .font(.subheadline)
                            .foregroundStyle(Theme.textPrimary)
                            .lineLimit(1)
                    } else {
                        Text("\((pairing.white ?? pairing.black)?.username ?? "?") : exempt")
                            .font(.subheadline)
                            .foregroundStyle(Theme.textSecondary)
                    }
                    Spacer()
                    Text(verbatim: resultText(pairing.result))
                        .font(.subheadline.weight(.semibold).monospacedDigit())
                        .foregroundStyle(pairing.result == nil ? Theme.emerald : Theme.textPrimary)
                }
            }
        }
        .card()
    }

    private func points(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(0...2)))
    }

    private func resultText(_ result: String?) -> String {
        switch result {
        case nil: String(localized: "en cours")
        case "1/2-1/2": "½-½"
        case "bye": "1"
        case "0-0": String(localized: "0-0 (double forfait)")
        case .some(let value): value
        }
    }

    private func load() async {
        do {
            let envelope: TournamentEnvelope = try await account.request("GET", "/tournaments/\(id)")
            apply(envelope.tournament)
            errorMessage = nil
        } catch is CancellationError {
        } catch let error as APIError where error.status == 404 {
            isGone = true
            tournament = nil
        } catch {
            errorMessage = describe(error)
        }
    }

    private func apply(_ new: RemoteTournament) {
        tournament = new
        if new.status == "finished", new.joined {
            model.engagement.noteTournament(new.id)
            model.sync.schedule()
        }
        // Nouvelle ronde : ma partie s'ouvre d'elle-même, une seule fois.
        // Tant qu'une autre partie est à l'écran, on attend : la suivante s'ouvrira à sa fermeture.
        if let gameID = new.myGameId, model.onlineSession == nil, model.activeSession == nil,
           openedGames.insert(gameID).inserted {
            model.openOnlineGame(gameID)
        }
    }

    private func act(_ action: String) async {
        isWorking = true
        defer { isWorking = false }
        do {
            let envelope: TournamentEnvelope = try await account.request("POST", "/tournaments/\(id)/\(action)")
            apply(envelope.tournament)
            errorMessage = nil
        } catch {
            errorMessage = describe(error)
        }
    }

    private func leave() async {
        isWorking = true
        defer { isWorking = false }
        do {
            let _: OKResponse = try await account.request("POST", "/tournaments/\(id)/leave")
            dismiss()
        } catch {
            errorMessage = describe(error)
        }
    }
}
