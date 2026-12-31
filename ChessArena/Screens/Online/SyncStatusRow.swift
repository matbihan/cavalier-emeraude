import SwiftUI

/// État de la synchronisation de la progression, dans la rubrique « Compte en ligne ».
struct SyncStatusRow: View {
    let sync: ProgressSync

    @State private var confirmReplace = false

    var body: some View {
        switch sync.status {
        case .waiting, .syncing:
            HStack {
                Label("Synchronisation de ta progression…", systemImage: "arrow.triangle.2.circlepath")
                Spacer()
                ProgressView()
            }
            .font(.subheadline)
            .foregroundStyle(Theme.textSecondary)
        case .done:
            Label("Progression synchronisée", systemImage: "checkmark.icloud.fill")
                .font(.subheadline)
                .foregroundStyle(Theme.emerald)
        case .failed:
            HStack {
                Label("Progression en attente de synchronisation", systemImage: "icloud.slash")
                    .font(.subheadline)
                    .foregroundStyle(Theme.textSecondary)
                Spacer()
                Button("Réessayer") { Task { await sync.synchronize() } }
            }
        case .otherAccount:
            VStack(alignment: .leading, spacing: 6) {
                Label("La progression de cet appareil vient d'un autre compte", systemImage: "person.2.fill")
                    .font(.subheadline.weight(.semibold))
                Text("Elle n'est pas synchronisée avec le compte ouvert. Choisis ce qu'elle doit devenir.")
                    .font(.caption)
                    .foregroundStyle(Theme.textSecondary)
            }
            Button("L'ajouter à ce compte") { Task { await sync.addToCurrentAccount() } }
            Button("La remplacer par celle de ce compte…", role: .destructive) { confirmReplace = true }
                .confirmationDialog("Remplacer la progression de cet appareil ?", isPresented: $confirmReplace, titleVisibility: .visible) {
                    Button("Remplacer", role: .destructive) { Task { await sync.replaceWithCurrentAccount() } }
                    Button("Annuler", role: .cancel) {}
                } message: {
                    Text("L'historique, les problèmes, les leçons, les missions et les succès de cet appareil seront effacés. Ce qui a déjà été synchronisé avec l'autre compte y reste.")
                }
        }
    }
}
