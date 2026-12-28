import ChessCore
import SwiftUI

/// Classement Glicko-2 par cadence, fourni par le serveur.
struct LeaderboardView: View {
    @Environment(AccountModel.self) private var account

    private enum Phase {
        case loading
        case loaded(LeaderboardResponse)
        case failed(String)
    }

    @State private var category = TimeControl.Category.blitz
    @State private var phase = Phase.loading
    @State private var showAccount = false

    var body: some View {
        ScrollView {
            VStack(spacing: Theme.spacing) {
                if !account.isConfigured {
                    message(symbol: "server.rack", text: "Le serveur multijoueur n'est pas configuré dans cette version.")
                } else if !account.isSignedIn {
                    VStack(spacing: 12) {
                        message(symbol: "trophy.fill", text: "Connecte-toi pour consulter le classement et y figurer après ta première partie classée.")
                        Button("Se connecter ou créer un compte") { showAccount = true }
                            .buttonStyle(PrimaryButtonStyle())
                    }
                } else {
                    Picker("Cadence", selection: $category) {
                        ForEach(TimeControl.Category.allCases, id: \.self) { Text($0.frenchName).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    content
                }
            }
            .padding(Theme.spacing)
        }
        .arenaBackground()
        .navigationTitle("Classement")
        .refreshable { await load() }
        .task(id: "\(category.rawValue)-\(account.isSignedIn)") { await load() }
        .sheet(isPresented: $showAccount) { AccountView() }
    }

    @ViewBuilder
    private var content: some View {
        switch phase {
        case .loading:
            ProgressView().padding(.top, 40)
        case .failed(let text):
            VStack(spacing: 12) {
                message(symbol: "wifi.exclamationmark", text: LocalizedStringKey(text))
                Button("Réessayer") { Task { await load() } }
                    .buttonStyle(SecondaryButtonStyle())
            }
        case .loaded(let board):
            if let me = board.me {
                HStack {
                    Text("Ton rang").font(.arenaHeadline).foregroundStyle(Theme.textPrimary)
                    Spacer()
                    Text(verbatim: "nº \(me.rank)").font(.arenaNumber).foregroundStyle(Theme.gold)
                    Text(verbatim: "· \(me.rating)\(me.provisional ? "?" : "")").font(.arenaNumber).foregroundStyle(Theme.textPrimary)
                }
                .card()
            } else {
                Text("Joue une partie classée dans cette cadence pour entrer au classement.")
                    .font(.footnote)
                    .foregroundStyle(Theme.textSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            if board.entries.isEmpty {
                message(symbol: "trophy", text: "Aucun joueur classé dans cette cadence pour l'instant.")
            } else {
                VStack(spacing: 0) {
                    ForEach(board.entries) { entry in
                        LeaderboardRow(entry: entry, isMe: entry.userId == account.user?.id)
                        if entry.id != board.entries.last?.id { Divider().overlay(Theme.border) }
                    }
                }
                .card(padding: 6)
                Text("Classement Glicko-2. Le « ? » signale un classement provisoire, encore peu fiable faute de parties.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }

    private func message(symbol: String, text: LocalizedStringKey) -> some View {
        VStack(spacing: 12) {
            Image(systemName: symbol).font(.system(size: 40, weight: .semibold)).foregroundStyle(Theme.gold)
            Text(text)
                .font(.subheadline)
                .foregroundStyle(Theme.textSecondary)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 30)
    }

    private func load() async {
        guard account.isConfigured, account.isSignedIn else { return }
        if case .loaded = phase {} else { phase = .loading }
        do {
            let board: LeaderboardResponse = try await account.request("GET", "/leaderboard", query: ["category": category.rawValue])
            phase = .loaded(board)
        } catch is CancellationError {
        } catch {
            phase = .failed((error as? APIError)?.message ?? APIError.unreachable.message)
        }
    }
}

private struct LeaderboardRow: View {
    let entry: LeaderboardEntry
    let isMe: Bool

    var body: some View {
        HStack(spacing: 12) {
            Text(verbatim: "\(entry.rank)")
                .font(.subheadline.weight(.bold).monospacedDigit())
                .foregroundStyle(entry.rank <= 3 ? Theme.gold : Theme.textSecondary)
                .frame(width: 30)
            AvatarView(symbol: entry.avatar, color: isMe ? Theme.emerald : Color(hex: 0x5B6480), size: 34)
            VStack(alignment: .leading, spacing: 1) {
                Text(verbatim: entry.username)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(isMe ? Theme.emerald : Theme.textPrimary)
                    .lineLimit(1)
                Text("\(entry.games) partie(s) classée(s)")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
            Spacer(minLength: 4)
            Text(verbatim: "\(entry.rating)\(entry.provisional ? "?" : "")")
                .font(.arenaNumber)
                .foregroundStyle(Theme.textPrimary)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }
}
