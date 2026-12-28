import SwiftUI

/// Messagerie minimale entre deux amis : texte seul, les cent derniers messages.
struct ConversationView: View {
    let friend: SocialUser

    @Environment(AppModel.self) private var model
    @Environment(AccountModel.self) private var account

    @State private var messages: [ChatMessage] = []
    @State private var draft = ""
    @State private var errorMessage: String?
    @State private var isSending = false
    @State private var loaded = false
    @State private var showChallenge = false
    @State private var showReport = false
    @State private var confirmBlock = false
    @State private var blockedFromReport = false
    @Environment(\.dismiss) private var dismiss
    @FocusState private var focused: Bool

    static let maxLength = 500

    private var trimmed: String { draft.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 6) {
                    if loaded, messages.isEmpty {
                        Text("Aucun message. Écris le premier !")
                            .font(.footnote)
                            .foregroundStyle(Theme.textSecondary)
                            .padding(.top, 40)
                    }
                    ForEach(messages) { message in
                        bubble(message).id(message.id)
                    }
                }
                .padding(Theme.spacing)
            }
            .scrollDismissesKeyboard(.interactively)
            .onChange(of: messages.last?.id) {
                guard let last = messages.last?.id else { return }
                withAnimation(Theme.quick) { proxy.scrollTo(last, anchor: .bottom) }
            }
        }
        .safeAreaInset(edge: .bottom) { composer }
        .arenaBackground()
        .navigationTitle(Text(verbatim: friend.username))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showChallenge = true
                } label: {
                    Image(systemName: "flag.2.crossed.fill")
                }
                .accessibilityLabel(Text("Défier \(friend.username)"))
            }
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button("Signaler", systemImage: "exclamationmark.bubble") { showReport = true }
                    Button("Bloquer", systemImage: "hand.raised", role: .destructive) { confirmBlock = true }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
                .accessibilityLabel(Text("Signaler ou bloquer"))
            }
        }
        .sheet(isPresented: $showChallenge) { ChallengeSheet(friend: friend) }
        .sheet(isPresented: $showReport, onDismiss: {
            // Bloqué : la conversation n'existe plus, on revient à la liste d'amis une fois la confirmation lue.
            if blockedFromReport { leave() }
        }) {
            ReportSheet(user: friend) { blocked in blockedFromReport = blocked }
        }
        .confirmationDialog("Bloquer \(friend.username) ?", isPresented: $confirmBlock, titleVisibility: .visible) {
            Button("Bloquer et effacer la conversation", role: .destructive) {
                Task {
                    do {
                        try await account.block(friend.id)
                        leave()
                    } catch {
                        errorMessage = describe(error)
                    }
                }
            }
            Button("Annuler", role: .cancel) {}
        } message: {
            Text("Vous ne pourrez plus vous écrire, vous défier ni être appariés. Ce joueur n'en est pas averti.")
        }
        .task {
            model.social.openConversationID = friend.id
            defer { model.social.openConversationID = nil }
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(4))
            }
        }
    }

    private func bubble(_ message: ChatMessage) -> some View {
        HStack {
            if message.mine { Spacer(minLength: 48) }
            VStack(alignment: message.mine ? .trailing : .leading, spacing: 3) {
                Text(verbatim: message.body)
                    .font(.subheadline)
                    .foregroundStyle(message.mine ? Theme.onAccent : Theme.textPrimary)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(message.mine ? Theme.emerald : Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                HStack(spacing: 4) {
                    Text(Date(timeIntervalSince1970: Double(message.createdAt) / 1000), format: .dateTime.day().month(.abbreviated).hour().minute())
                    if message.mine, message.read { Text("· Lu") }
                }
                .font(.caption2)
                .foregroundStyle(Theme.textSecondary)
            }
            if !message.mine { Spacer(minLength: 48) }
        }
        .accessibilityElement(children: .combine)
    }

    private var composer: some View {
        VStack(alignment: .leading, spacing: 6) {
            if let errorMessage {
                Text(verbatim: errorMessage).font(.caption).foregroundStyle(Theme.danger)
            }
            HStack(alignment: .bottom, spacing: 8) {
                TextField("Message", text: $draft, axis: .vertical)
                    .lineLimit(1...4)
                    .focused($focused)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(Theme.surfaceRaised, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                Button {
                    Task { await send() }
                } label: {
                    Image(systemName: "arrow.up.circle.fill").font(.system(size: 32))
                }
                .disabled(trimmed.isEmpty || draft.count > Self.maxLength || isSending)
                .accessibilityLabel(Text("Envoyer"))
            }
            if draft.count > Self.maxLength - 50 {
                Text(verbatim: "\(draft.count) / \(Self.maxLength)")
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(draft.count > Self.maxLength ? Theme.danger : Theme.textSecondary)
            }
        }
        .padding(.horizontal, Theme.spacing)
        .padding(.vertical, 8)
        .background(Theme.surface)
    }

    private func leave() {
        Task { await model.social.refresh() }
        dismiss()
    }

    private func load() async {
        do {
            let response: ConversationResponse = try await account.request("GET", "/friends/\(friend.id)/messages")
            let changed = response.messages != messages
            if changed { messages = response.messages }
            loaded = true
            // La lecture marque les messages reçus comme lus : les pastilles se mettent à jour.
            if changed { await model.social.refresh() }
            if errorMessage != nil, !isSending { errorMessage = nil }
        } catch is CancellationError {
        } catch {
            errorMessage = describe(error)
        }
    }

    private func send() async {
        let text = trimmed
        guard !text.isEmpty else { return }
        isSending = true
        defer { isSending = false }
        do {
            let response: ConversationResponse = try await account.request("POST", "/friends/\(friend.id)/messages", body: MessageBody(body: text))
            messages = response.messages
            draft = ""
            errorMessage = nil
        } catch {
            errorMessage = describe(error)
        }
    }
}
