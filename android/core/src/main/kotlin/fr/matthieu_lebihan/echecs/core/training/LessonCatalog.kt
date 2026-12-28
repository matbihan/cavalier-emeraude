package fr.matthieu_lebihan.echecs.core

/**
 * Leçons originales de ChessArena. Les textes sont en français ; chaque leçon et chaque étape ayant un
 * rang stable, ils pourront être déplacés dans un catalogue de traductions sans changer le modèle.
 *
 * Fichier produit mécaniquement à partir de LessonCatalog.swift : les textes sont identiques au caractère près.
 */
object LessonCatalog {
    fun lesson(id: String): Lesson? = all.firstOrNull { it.id == id }

    internal val pieces = Lesson(
        id = "pieces", title = "Le déplacement des pièces",
        summary = "Tour, fou, dame, cavalier, roi et pion : comment chacun se déplace et capture.",
        symbol = "arrow.up.and.down.and.arrow.left.and.right", level = LessonLevel.beginner,
        steps = listOf(
            LessonStep.explain("La tour se déplace en ligne droite, le long des colonnes et des rangées, d'autant de cases qu'elle veut. Elle ne saute pas par-dessus les autres pièces.",
                     fen = "4k3/8/8/8/3R4/8/8/4K3 w - - 0 1", marks = listOf("d1", "d2", "d3", "d5", "d6", "d7", "d8", "a4", "b4", "c4", "e4", "f4", "g4", "h4")),
            LessonStep.exercise("Une pièce capture en prenant la place de la pièce adverse. Capture le pion noir avec ta tour.",
                      fen = "4k3/8/8/3p4/8/8/8/3RK3 w - - 0 1", moves = listOf("d1d5"), checked = false,
                      hint = "La tour monte le long de la colonne d.", success = "La tour a traversé la colonne d'un seul trait."),
            LessonStep.explain("Le fou se déplace en diagonale. Il reste toute la partie sur les cases de sa couleur de départ.",
                     fen = "4k3/8/8/8/3B4/8/8/4K3 w - - 0 1", marks = listOf("a1", "b2", "c3", "e5", "f6", "g7", "h8", "a7", "b6", "c5", "e3", "f2", "g1")),
            LessonStep.exercise("Capture le cavalier noir avec ton fou.",
                      fen = "4k3/6n1/8/8/3B4/8/8/4K3 w - - 0 1", moves = listOf("d4g7"), checked = false,
                      hint = "Suis la grande diagonale vers le coin en haut à droite."),
            LessonStep.explain("La dame réunit les déplacements de la tour et du fou : lignes droites et diagonales. C'est la pièce la plus puissante.",
                     fen = "4k3/8/8/8/3Q4/8/8/4K3 w - - 0 1", marks = listOf("d1", "d8", "a4", "h4", "a1", "h8", "a7", "g1")),
            LessonStep.explain("Le cavalier avance en « L » : deux cases dans une direction, puis une case de côté. C'est la seule pièce qui saute par-dessus les autres.",
                     fen = "4k3/8/8/8/3N4/8/8/4K3 w - - 0 1", marks = listOf("b3", "b5", "c2", "c6", "e2", "e6", "f3", "f5")),
            LessonStep.exercise("Ton cavalier est entouré de pions, mais il peut sauter. Capture la tour noire.",
                      fen = "4k3/8/8/2r5/2P1P3/3N4/8/4K3 w - - 0 1", moves = listOf("d3c5"),
                      hint = "Deux cases vers le haut, une case vers la gauche."),
            LessonStep.explain("Le roi se déplace d'une seule case, dans toutes les directions. Il ne peut jamais aller sur une case attaquée par l'adversaire.",
                     fen = "4k3/8/8/8/3K4/8/8/8 w - - 0 1", marks = listOf("c3", "c4", "c5", "d3", "d5", "e3", "e4", "e5")),
            LessonStep.explain("Le pion avance tout droit d'une case, ou de deux cases depuis sa case de départ. Il ne recule jamais et il capture en diagonale, d'une case vers l'avant.",
                     fen = "4k3/8/8/8/8/8/3P4/4K3 w - - 0 1", marks = listOf("d3", "d4")),
            LessonStep.exercise("Le pion capture en diagonale. Prends le fou noir.",
                      fen = "4k3/8/8/8/8/2b5/3P4/6K1 w - - 0 1", moves = listOf("d2c3"), checked = false,
                      hint = "Le fou est une case en avant, sur la gauche du pion."),
        )
    )

    internal val specialMoves = Lesson(
        id = "special-moves", title = "Roque, prise en passant, promotion",
        summary = "Les trois coups spéciaux que tout joueur doit connaître.",
        symbol = "sparkles", level = LessonLevel.beginner,
        steps = listOf(
            LessonStep.explain("Le roque met le roi à l'abri et active une tour en un seul coup : le roi se déplace de deux cases vers la tour, qui passe de l'autre côté. Conditions : ni le roi ni cette tour n'ont déjà bougé, aucune pièce entre eux, le roi n'est pas en échec et ne traverse pas une case attaquée.",
                     fen = "r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 0 1", arrow = "e1g1"),
            LessonStep.exercise("Mets ton roi à l'abri : fais le petit roque. Déplace le roi de deux cases vers la droite.",
                      fen = "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", moves = listOf("e1g1"), checked = false,
                      hint = "Prends le roi et pose-le sur la case g1.", success = "Le roi est à l'abri et la tour est entrée en jeu."),
            LessonStep.explain("La prise en passant : quand un pion adverse avance de deux cases et se retrouve à côté de ton pion, tu peux le capturer comme s'il n'avait avancé que d'une case. Ce droit ne dure qu'un coup.",
                     fen = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", arrow = "e5d6"),
            LessonStep.exercise("Le pion noir vient d'avancer de deux cases. Prends-le en passant.",
                      fen = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", moves = listOf("e5d6"), checked = false,
                      hint = "Ton pion va sur la case que le pion noir a traversée."),
            LessonStep.explain("La promotion : un pion qui atteint la dernière rangée se transforme en dame, tour, fou ou cavalier, au choix. On choisit presque toujours la dame.",
                     fen = "8/P5k1/8/8/8/8/8/4K3 w - - 0 1", arrow = "a7a8"),
            LessonStep.exercise("Avance ton pion jusqu'au bout et choisis une dame.",
                      fen = "8/P5k1/8/8/8/8/8/4K3 w - - 0 1", moves = listOf("a7a8q"), checked = false,
                      hint = "Pousse le pion en a8, puis choisis la dame."),
            LessonStep.exercise("Parfois, un cavalier vaut mieux qu'une dame. Trouve la promotion qui fait échec au roi et attaque la dame noire en même temps.",
                      fen = "8/3q1P1k/8/8/8/8/6PP/6K1 w - - 0 1", moves = listOf("f7f8n"),
                      hint = "Choisis le cavalier : depuis f8, il attaque à la fois h7 et d7.", success = "Échec et attaque de la dame : le cavalier la capturera au coup suivant."),
        )
    )

    internal val checkAndMate = Lesson(
        id = "check-and-mate", title = "Échec, mat et pat",
        summary = "Attaquer le roi, le mater, et éviter le piège du pat.",
        symbol = "crown.fill", level = LessonLevel.beginner,
        steps = listOf(
            LessonStep.explain("Quand une pièce attaque le roi, il est en échec et il faut y répondre tout de suite. Trois parades existent : capturer la pièce qui attaque, interposer une pièce, ou déplacer le roi.",
                     fen = "4k3/8/8/8/1b6/8/8/1R2K3 w - - 0 1", marks = listOf("b4", "e1")),
            LessonStep.exercise("Le fou noir fait échec à ton roi. Pare l'échec en capturant le fou.",
                      fen = "4k3/8/8/8/1b6/8/8/1R2K3 w - - 0 1", moves = listOf("b1b4"),
                      hint = "Ta tour est sur la même colonne que le fou."),
            LessonStep.explain("Échec et mat : le roi est en échec et aucune parade n'existe. La partie est gagnée. Ici, le roi noir est enfermé derrière ses propres pions.",
                     fen = "3R2k1/5ppp/8/8/8/8/8/6K1 b - - 0 1", marks = listOf("d8", "g8")),
            LessonStep.exercise("À toi : fais échec et mat en un coup.",
                      fen = "6k1/5ppp/8/8/8/8/8/3R2K1 w - - 0 1", moves = listOf("d1d8"), mate = true,
                      hint = "Le roi noir ne peut pas quitter la dernière rangée.", success = "Mat : aucune case de fuite, rien à interposer."),
            LessonStep.explain("Le pat : le joueur au trait n'est pas en échec, mais n'a aucun coup légal. La partie est nulle. Avec un gros avantage, c'est le piège à éviter. Ici, c'est aux Noirs de jouer et leur roi ne peut aller nulle part.",
                     fen = "7k/5Q2/6K1/8/8/8/8/8 b - - 0 1", marks = listOf("h8")),
            LessonStep.exercise("Tu as une dame de plus. Trouve un mat en un coup, sans tomber dans le pat.",
                      fen = "7k/4Q3/6K1/8/8/8/8/8 w - - 0 1", moves = listOf("e7e8"), mate = true,
                      hint = "Il faut un échec auquel le roi ne peut pas échapper. Dame en f7 serait pat !"),
        )
    )

    internal val values = Lesson(
        id = "values", title = "La valeur des pièces",
        summary = "Savoir ce que vaut chaque pièce pour choisir les bons échanges.",
        symbol = "scalemass.fill", level = LessonLevel.beginner,
        steps = listOf(
            LessonStep.explain("Pour comparer les pièces, on leur donne une valeur en pions : cavalier 3, fou 3, tour 5, dame 9. Le roi n'a pas de valeur : le perdre, c'est perdre la partie. Ces chiffres sont des repères, pas des règles.",
                     fen = "4k3/8/8/8/8/8/8/RNBQK3 w - - 0 1"),
            LessonStep.explain("Avant de capturer, regarde si la pièce visée est défendue. Prendre un cavalier (3) avec une tour (5) qui sera reprise, c'est perdre 2 points.",
                     fen = "6k1/3b1ppp/8/1p6/n2R4/8/5PPP/6K1 w - - 0 1", marks = listOf("a4", "b5", "d7")),
            LessonStep.exercise("Ta tour peut prendre le cavalier ou le fou. L'un est défendu, l'autre non : choisis la bonne capture.",
                      fen = "6k1/3b1ppp/8/1p6/n2R4/8/5PPP/6K1 w - - 0 1", moves = listOf("d4d7"),
                      hint = "Le cavalier est protégé par le pion b5. Et le fou ?", success = "Le fou n'était défendu par personne : une pièce gagnée sans rien donner."),
        )
    )

    internal val basicMates = Lesson(
        id = "basic-mates", title = "Les mats à connaître",
        summary = "Mat du couloir, mat de l'escalier, baiser de la mort, mat à l'étouffée.",
        symbol = "flag.checkered", level = LessonLevel.beginner,
        steps = listOf(
            LessonStep.explain("Le mat du couloir : un roi coincé derrière ses pions, sur la dernière rangée, est mat dès qu'une tour ou une dame y arrive sans pouvoir être capturée ni bloquée.",
                     fen = "6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", arrow = "d1d8"),
            LessonStep.exercise("Fais le mat du couloir.",
                      fen = "6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1", moves = listOf("d1d8"), mate = true),
            LessonStep.explain("Le mat de l'escalier : deux tours se relaient. L'une interdit une rangée au roi, l'autre fait échec sur la suivante, et le roi recule jusqu'au bord.",
                     fen = "8/6k1/R7/1R6/8/8/8/6K1 w - - 0 1", marks = listOf("a6", "b5")),
            LessonStep.exercise("La tour en a6 interdit la sixième rangée. Fais mat en deux coups avec tes deux tours.",
                      fen = "8/6k1/R7/1R6/8/8/8/6K1 w - - 0 1", moves = listOf("b5b7", "g7g8", "a6a8"), mate = true,
                      hint = "Fais d'abord échec sur la septième rangée pour repousser le roi sur la dernière.", success = "Une tour garde la septième rangée, l'autre mate sur la huitième."),
            LessonStep.explain("Le baiser de la mort : la dame se colle au roi adverse, protégée par une autre pièce. Le roi ne peut ni la prendre ni fuir.",
                     fen = "6k1/8/5QK1/8/8/8/8/8 w - - 0 1", arrow = "f6g7"),
            LessonStep.exercise("Ton roi soutient ta dame. Fais mat en un coup.",
                      fen = "6k1/8/5QK1/8/8/8/8/8 w - - 0 1", moves = listOf("f6g7"), mate = true),
            LessonStep.exercise("Le mat à l'étouffée : le roi est enfermé par ses propres pièces et seul un cavalier peut l'atteindre. Trouve-le.",
                      fen = "6rk/6pp/8/6N1/8/8/8/6K1 w - - 0 1", moves = listOf("g5f7"), mate = true,
                      hint = "Le cavalier saute par-dessus les pions.", success = "Le roi étouffe au milieu de ses propres pièces."),
        )
    )

    internal val fork = Lesson(
        id = "fork", title = "La fourchette",
        summary = "Attaquer deux pièces à la fois : l'adversaire ne peut en sauver qu'une.",
        symbol = "arrow.triangle.branch", level = LessonLevel.intermediate,
        steps = listOf(
            LessonStep.explain("Une fourchette est une attaque double : une seule pièce en menace deux en même temps. Quand l'une des deux est le roi, l'adversaire doit parer l'échec et abandonne l'autre.",
                     fen = "2q3k1/4Nppp/8/8/8/8/5PPP/6K1 b - - 0 1", marks = listOf("e7", "c8", "g8")),
            LessonStep.exercise("Trouve la fourchette de cavalier qui attaque à la fois le roi et la dame, puis encaisse.",
                      fen = "2q3k1/5ppp/8/3N4/8/8/5PPP/6K1 w - - 0 1", moves = listOf("d5e7", "g8f8", "e7c8"),
                      hint = "Cherche une case d'où le cavalier fait échec.", success = "Le roi a dû bouger, et la dame est tombée."),
            LessonStep.exercise("Même un pion peut faire une fourchette. Attaque la tour et le cavalier d'un seul coup.",
                      fen = "6k1/pp3ppp/3r1n2/8/4P3/2N3P1/PP3P1P/R5K1 w - - 0 1", moves = listOf("e4e5"),
                      hint = "Un pion attaque les deux cases en diagonale devant lui."),
            LessonStep.exercise("La dame adore les fourchettes. Fais échec au roi tout en attaquant la tour, qui n'est pas protégée.",
                      fen = "6k1/5pp1/7p/r7/8/8/5PPP/3Q2K1 w - - 0 1", moves = listOf("d1d8", "g8h7", "d8a5"),
                      hint = "Depuis la dernière rangée, la dame voit aussi la diagonale qui mène à la tour."),
        )
    )

    internal val pin = Lesson(
        id = "pin", title = "Le clouage",
        summary = "Une pièce clouée ne peut plus bouger sans exposer une pièce plus précieuse.",
        symbol = "pin.fill", level = LessonLevel.intermediate,
        steps = listOf(
            LessonStep.explain("Une pièce est clouée quand elle se trouve entre une pièce adverse qui l'attaque et une pièce plus précieuse. Si c'est le roi qui est derrière, elle n'a plus le droit de bouger. Ici, le cavalier noir est cloué par la tour.",
                     fen = "4k3/ppp2ppp/3p4/4n3/8/8/PPP2PPP/4R1K1 w - - 0 1", marks = listOf("e1", "e5", "e8")),
            LessonStep.exercise("Le cavalier cloué ne peut pas s'enfuir. Attaque-le avec un pion pour le gagner.",
                      fen = "4k3/ppp2ppp/3p4/4n3/8/8/PPP2PPP/4R1K1 w - - 0 1", moves = listOf("f2f4"),
                      hint = "Une pièce clouée est une cible immobile : attaque-la avec la pièce la moins chère.", success = "Le cavalier ne peut pas bouger : il sera pris au coup suivant."),
            LessonStep.exercise("Cloue la dame noire sur son roi. Elle n'aura plus qu'à se donner contre ta tour.",
                      fen = "4k3/ppp2ppp/8/4q3/8/2N5/PPP2PPP/R4K2 w - - 0 1", moves = listOf("a1e1", "e5e1", "f1e1"),
                      hint = "La dame et le roi noirs sont sur la même colonne.", success = "Une tour contre une dame : excellent échange, et tu restes avec un cavalier de plus."),
        )
    )

    internal val skewer = Lesson(
        id = "skewer", title = "L'enfilade",
        summary = "Attaquer une pièce précieuse pour gagner celle qui se cache derrière.",
        symbol = "arrow.right.to.line", level = LessonLevel.intermediate,
        steps = listOf(
            LessonStep.explain("L'enfilade est un clouage à l'envers : la pièce la plus précieuse est devant. Quand elle s'écarte, celle de derrière est capturée.",
                     fen = "4q3/8/8/4k3/8/8/8/4R1K1 b - - 0 1", marks = listOf("e1", "e5", "e8")),
            LessonStep.exercise("Fais échec au roi sur la colonne : quand il s'écartera, la dame placée derrière lui tombera.",
                      fen = "4q3/8/8/4k3/8/8/8/R5K1 w - - 0 1", moves = listOf("a1e1", "e5d5", "e1e8"),
                      hint = "Le roi et la dame noirs sont alignés sur la colonne e."),
            LessonStep.exercise("Même idée en diagonale, avec le fou. Gagne la tour.",
                      fen = "7r/8/8/4k3/8/8/5PPP/2B3K1 w - - 0 1", moves = listOf("c1b2", "e5e6", "b2h8"),
                      hint = "Le roi et la tour sont sur la grande diagonale."),
        )
    )

    internal val discovery = Lesson(
        id = "discovery", title = "L'attaque à la découverte",
        summary = "Déplacer une pièce pour démasquer l'attaque d'une autre.",
        symbol = "eye.fill", level = LessonLevel.intermediate,
        steps = listOf(
            LessonStep.explain("Une attaque à la découverte se produit quand une pièce, en se déplaçant, ouvre la ligne d'une pièce placée derrière elle. Si la pièce qui bouge crée elle aussi une menace, l'adversaire en a deux à parer.",
                     fen = "6k1/5ppp/8/3q4/8/3B4/5PPP/3R2K1 w - - 0 1", marks = listOf("d1", "d3", "d5")),
            LessonStep.exercise("Ton fou masque l'attaque de ta tour sur la dame. Écarte-le avec un échec, puis prends la dame.",
                      fen = "6k1/5ppp/8/3q4/8/3B4/5PPP/3R2K1 w - - 0 1", moves = listOf("d3h7", "g8h7", "d1d5"),
                      hint = "Le fou peut se sacrifier avec échec : les Noirs n'auront pas le temps de sauver leur dame.", success = "Un fou donné, une dame gagnée."),
            LessonStep.explain("L'échec double est la découverte la plus forte : la pièce qui bouge fait échec, et celle qu'elle démasque aussi. On ne peut ni capturer ni bloquer deux pièces à la fois : seul le roi peut bouger.",
                     fen = "rnbqkb1r/pppp1ppp/4N3/8/8/8/PPPP1PPP/RNBQR1K1 w kq - 0 1", marks = listOf("e1", "e6", "e8")),
            LessonStep.exercise("Déplace ton cavalier pour donner un échec double. Le roi noir n'a aucune case : c'est mat.",
                      fen = "rnbqkb1r/pppp1ppp/4N3/8/8/8/PPPP1PPP/RNBQR1K1 w kq - 0 1", moves = listOf("e6c7"), mate = true,
                      hint = "Le cavalier doit faire échec lui-même en libérant la colonne de la tour."),
        )
    )

    internal val openingPrinciples = Lesson(
        id = "opening-principles", title = "Bien commencer une partie",
        summary = "Centre, développement, roque : les principes d'ouverture, et le piège du mat du berger.",
        symbol = "play.fill", level = LessonLevel.beginner,
        steps = listOf(
            LessonStep.explain("Premier principe : occupe le centre. Les quatre cases centrales sont les plus importantes de l'échiquier, car les pièces qui s'y trouvent rayonnent partout.",
                     fen = Position.startFEN, marks = listOf("d4", "e4", "d5", "e5")),
            LessonStep.exercise("Joue un premier coup qui installe un pion au centre.",
                      fen = Position.startFEN, moves = listOf("e2e4"), alternatives = listOf("d2d4"), checked = false,
                      hint = "Le pion du roi ou celui de la dame, de deux cases."),
            LessonStep.explain("Deuxième principe : développe tes pièces, c'est-à-dire sors-les de leur case de départ. D'abord les cavaliers et les fous, vers le centre. Évite de jouer deux fois la même pièce et de sortir la dame trop tôt.",
                     fen = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", arrow = "g1f3"),
            LessonStep.exercise("Développe un cavalier vers le centre.",
                      fen = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2", moves = listOf("g1f3"), alternatives = listOf("b1c3"), checked = false,
                      hint = "Un cavalier est mieux placé en f3 ou en c3 qu'au bord de l'échiquier."),
            LessonStep.explain("Troisième principe : roque tôt pour mettre ton roi à l'abri et relier tes tours. Une bonne ouverture tient en trois idées : centre, développement, roque.",
                     fen = "r1bqk2r/pppp1ppp/2n2n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4", arrow = "e1g1"),
            LessonStep.explain("Le mat du berger est le piège le plus connu des débutants : la dame et le fou blancs visent ensemble le pion f7, défendu seulement par le roi.",
                     fen = "r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3", marks = listOf("h5", "c4", "f7")),
            LessonStep.exercise("Tu as les Noirs. Les Blancs menacent mat en f7 : pare la menace.",
                      fen = "r1bqkbnr/pppp1ppp/2n5/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR b KQkq - 3 3", moves = listOf("g7g6"), alternatives = listOf("d8e7", "d8f6", "g8h6"),
                      hint = "Chasse la dame avec un pion, ou défends f7 avec ta dame ou ton cavalier.", success = "La menace est parée, et la dame blanche, sortie trop tôt, va perdre du temps."),
            LessonStep.exercise("Ici, les Noirs ont oublié la menace. Punis-les.",
                      fen = "r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR w KQkq - 4 4", moves = listOf("h5f7"), mate = true,
                      success = "Le mat du berger. À toi de ne jamais le subir."),
        )
    )

    internal val pawnEndings = Lesson(
        id = "pawn-endings", title = "Finales : roi et pion",
        summary = "La règle du carré et l'opposition, les deux outils de base des finales.",
        symbol = "flag.2.crossed.fill", level = LessonLevel.intermediate,
        steps = listOf(
            LessonStep.explain("La règle du carré : trace un carré dont un côté va du pion jusqu'à sa case de promotion. Si le roi adverse ne peut pas entrer dans ce carré à son tour de jeu, il n'arrêtera pas le pion.",
                     fen = "8/8/8/8/P7/8/8/3k2K1 w - - 0 1", marks = listOf("a4", "a8", "e8", "e4")),
            LessonStep.exercise("Le roi noir est loin du carré de ton pion. Fonce vers la promotion.",
                      fen = "8/8/8/8/P7/8/8/3k2K1 w - - 0 1", moves = listOf("a4a5"), checked = false,
                      hint = "Inutile d'aider le pion avec le roi : il arrive tout seul."),
            LessonStep.explain("L'opposition : deux rois face à face, séparés par une case. Celui qui doit jouer doit céder le passage. Avoir l'opposition, c'est obliger l'autre à jouer.",
                     fen = "8/4k3/8/4K3/4P3/8/8/8 b - - 0 1", marks = listOf("e5", "e7")),
            LessonStep.exercise("Place ton roi devant ton pion, face au roi noir, pour prendre l'opposition. C'est le seul coup qui gagne.",
                      fen = "8/4k3/8/3K4/4P3/8/8/8 w - - 0 1", moves = listOf("d5e5"),
                      hint = "Le roi doit passer devant le pion, pas l'inverse.", success = "Les Noirs doivent céder le passage : ton roi escortera le pion jusqu'à la promotion."),
        )
    )

    // Déclaré après les leçons : un `object` Kotlin initialise ses propriétés dans l'ordre du fichier.
    val all: List<Lesson> = listOf(pieces, specialMoves, checkAndMate, values, basicMates, fork, pin, skewer, discovery, openingPrinciples, pawnEndings)
}
