import SwiftUI

/// Every profession, with how many of its crafts make money at this auction house right now.
struct ProfessionsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var isShowingInfo = false

    static let about = "What each profession can make, and what is left after buying the materials at this auction house's prices and paying the 5% cut. Materials are counted at the cheapest listing, or a vendor's price when a vendor sells them. The finished item is only counted at a price it really sells for."

    var body: some View {
        let summaries = model.craftSummaries
        ScreenScaffold(title: "Professions", scene: .item, showsBack: true, accessory: AnyView(menu)) {
            if model.recipes == nil {
                GlassPanel { PanelNote(title: "No recipes yet", message: "The recipe list didn't load. Check your connection and try again.") }
            } else {
                GlassPanel {
                    VStack(spacing: 0) {
                        ForEach(Array(summaries.enumerated()), id: \.element.id) { index, summary in
                            if index > 0 { RowDivider() }
                            row(summary)
                        }
                    }
                }
            }
        }
        .sheet(isPresented: $isShowingInfo) {
            InfoSheet(title: "About professions", message: Self.about, height: 430)
        }
    }

    private var menu: some View {
        GlassMenuButton(label: "Profession options") {
            Button("About professions", systemImage: "info.circle") { isShowingInfo = true }
        }
    }

    private func row(_ summary: Crafts.Summary) -> some View {
        NavigationLink(value: Route.profession(summary.id)) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(summary.name).font(.body.weight(.semibold)).foregroundStyle(Theme.text)
                    if model.isWaitingForPrices {
                        SkeletonBar(width: 120, height: 10)
                            .skeletonShimmer()
                            .padding(.vertical, 3)
                            .accessibilityLabel("Loading")
                    } else {
                        Text("\(summary.inProfit) of \(summary.recipes) crafts in profit")
                            .font(.footnote)
                            .foregroundStyle(Theme.muted)
                    }
                }
                Spacer(minLength: 8)
                if let profit = summary.best?.profit {
                    VStack(alignment: .trailing, spacing: 0) {
                        SignedMoney(copper: profit, font: .subheadline.weight(.heavy))
                        Text("best").font(.caption).foregroundStyle(Theme.muted)
                    }
                } else if !model.isWaitingForPrices {
                    Text("—").font(.subheadline.weight(.heavy)).foregroundStyle(Theme.muted).accessibilityHidden(true)
                }
                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.gold)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .contentShape(.rect)
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(.tapPlain)
    }
}

/// One profession's crafts at today's prices: what the materials cost, what the item sells for, what is left.
struct ProfessionScreen: View {
    @Environment(AppModel.self) private var model
    let professionID: Int

    private static let skills: [(level: Int?, title: String)] = [(nil, "Any skill level"), (225, "Skill 225 or less"),
                                                                 (150, "Skill 150 or less"), (75, "Skill 75 or less")]

    var body: some View {
        let sort = model.listPreferences.craftSort ?? .profit
        let maxSkill = model.listPreferences.craftMaxSkill
        let list = model.crafts(for: professionID)
        let resetKey = "\(sort.rawValue)|\(maxSkill ?? 0)"
        ScreenScaffold(title: model.recipes?.profession(professionID)?.name ?? "Profession", scene: .item, showsBack: true,
                       accessory: AnyView(menu(sort: sort, maxSkill: maxSkill))) {
            if sort != .profit || maxSkill != nil {
                FilterSummary(text: summary(sort: sort, maxSkill: maxSkill), actionTitle: "Reset") {
                    model.listPreferences.craftSort = nil
                    model.listPreferences.craftMaxSkill = nil
                }
            }
            if model.recipes == nil {
                GlassPanel { PanelNote(title: "No recipes yet", message: "The recipe list didn't load. Check your connection and try again.") }
            } else if model.isWaitingForPrices {
                GlassPanel { SkeletonRows(count: 7) }
            } else if list.crafts.isEmpty && list.cooldowns.isEmpty {
                GlassPanel {
                    PanelNote(title: "Nothing to price right now",
                              message: "None of these recipes has both a sale price to trust and every material for sale.")
                }
            } else {
                if !list.crafts.isEmpty {
                    PagedPanel(items: list.crafts, resetKey: resetKey, heading: list.crafts.count == 1 ? "1 craft" : "\(list.crafts.count) crafts") { craft in
                        CraftRow(craft: craft).id(craft.id)
                    }
                }
                if !list.cooldowns.isEmpty {
                    PagedPanel(items: list.cooldowns, resetKey: resetKey, heading: "On a cooldown") { craft in
                        CraftRow(craft: craft).id(craft.id)
                    }
                }
                if list.unpriced > 0 {
                    Text("\(list.unpriced) more \(list.unpriced == 1 ? "isn't" : "aren't") shown: the finished item has no sale price to trust, or a material isn't for sale.")
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(Theme.onParchment)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 6)
                }
            }
        }
    }

    /// Sort and skill level, from the "•••" button opposite Back.
    private func menu(sort: CraftSort, maxSkill: Int?) -> some View {
        @Bindable var model = model
        // Stored as nil for the usual order, so a saved choice is only ever a changed one.
        let sorting = Binding<CraftSort> { model.listPreferences.craftSort ?? .profit } set: { model.listPreferences.craftSort = $0 == .profit ? nil : $0 }
        return GlassMenuButton(label: "Craft options", isActive: sort != .profit || maxSkill != nil) {
            Picker("Sort", selection: sorting) {
                Text("Most profit").tag(CraftSort.profit)
                Text("Best margin").tag(CraftSort.margin)
            }
            .pickerStyle(.inline)
            Picker("Skill", selection: $model.listPreferences.craftMaxSkill) {
                ForEach(Self.skills, id: \.title) { Text($0.title).tag($0.level) }
            }
            .pickerStyle(.inline)
        }
        .sensoryFeedback(.selection, trigger: sort)
        .sensoryFeedback(.selection, trigger: maxSkill)
    }

    private func summary(sort: CraftSort, maxSkill: Int?) -> String {
        // Both together are kept short enough for one line.
        [sort == .margin ? (maxSkill == nil ? "Sorted by best margin" : "Best margin") : nil,
         Self.skills.first { $0.level == maxSkill && maxSkill != nil }?.title].compactMap { $0 }.joined(separator: " · ")
    }
}

/// A craft in a profession's list. Opens the craft's own page.
///
/// Laid out like `ItemRow`, with two differences that long craft lines need: the name and details take all the
/// width the profit leaves, and a line too long for a small screen shortens its words instead of widening the panel.
private struct CraftRow: View {
    @Environment(AppModel.self) private var model
    let craft: Craft

    var body: some View {
        let recipe = craft.recipe
        let item = model.item(recipe.item)
        NavigationLink(value: Route.craft(recipe.id)) {
            HStack(spacing: 12) {
                ItemIcon(item: item, size: 42, cornerRadius: 8)
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.name)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.qualityName(item.quality))
                        .lineLimit(2)
                    line("Skill \(recipe.skill) · materials", craft.cost)
                    line("Sells for", craft.sellEach, suffix: craft.made == 1 ? nil : "× \(craft.made.formatted())")
                    if let cooldown = recipe.cooldown {
                        Text("Once every \(Crafts.cooldownText(cooldown))").font(.caption).foregroundStyle(Theme.muted).lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let profit = craft.profit {
                    VStack(alignment: .trailing, spacing: 2) {
                        SignedMoney(copper: profit)
                        if let margin = craft.margin {
                            Text(Crafts.marginText(margin)).font(.caption).monospacedDigit().foregroundStyle(Theme.muted)
                        }
                    }
                    .fixedSize()
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .contentShape(.rect)
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(.tapPlain)
    }

    /// Muted words, then a price in coins. The words give way first when the row is short of room.
    private func line(_ label: String, _ copper: Copper?, suffix: String? = nil) -> some View {
        HStack(spacing: 4) {
            Text(label)
            MoneyText(copper: copper, short: true, font: .caption, color: Theme.muted, coinSize: 9)
            if let suffix { Text(suffix).fixedSize() }
        }
        .font(.caption)
        .foregroundStyle(Theme.muted)
        .lineLimit(1)
        .minimumScaleFactor(0.8)
    }
}

/// One craft: what goes into it, what each part costs here, and how the recipe is learned.
struct CraftScreen: View {
    @Environment(AppModel.self) private var model
    let recipeID: Int

    var body: some View {
        if let craft = model.craft(recipeID) {
            ScreenScaffold(title: model.recipes?.profession(craft.recipe.profession)?.name ?? "Craft", scene: .item, showsBack: true) {
                summaryPanel(craft)
                materialsPanel(craft)
                learnPanel(craft.recipe)
                Text("Prices move. Materials are counted at the cheapest listing; buying a lot will cost more.")
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(Theme.onParchment)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 6)
            }
        } else {
            ScreenScaffold(title: "Craft", scene: .item, showsBack: true) {
                GlassPanel { PanelNote(title: "Recipe not found", message: "This recipe is no longer in the list.") }
            }
        }
    }

    // MARK: - Summary

    private func summaryPanel(_ craft: Craft) -> some View {
        let recipe = craft.recipe
        let item = model.item(recipe.item)
        return GlassPanel {
            VStack(alignment: .leading, spacing: 12) {
                NavigationLink(value: Route.item(recipe.item)) {
                    HStack(spacing: 14) {
                        ItemIcon(item: item, size: 60, cornerRadius: 11, glow: 0.6)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.name)
                                .font(Theme.cinzel(21, weight: .heavy, relativeTo: .title2))
                                .foregroundStyle(Theme.qualityName(item.quality))
                                .shadow(color: .black, radius: 1, y: 1)
                                .multilineTextAlignment(.leading)
                                .minimumScaleFactor(0.75)
                                .accessibilityAddTraits(.isHeader)
                            Text(headline(recipe)).font(.footnote).foregroundStyle(Theme.muted)
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.tapPlain)
                .accessibilityHint("Opens the item's prices")
                GoldDivider()
                VStack(spacing: 5) {
                    stat("Materials") { money(craft.cost) }
                    stat("Sells for") {
                        HStack(spacing: 4) {
                            money(craft.sellEach)
                            if craft.sellEach != nil, craft.made != 1 {
                                Text("× \(craft.made.formatted())").font(.subheadline).foregroundStyle(Theme.muted)
                            }
                        }
                    }
                    if let income = craft.income { stat("After the 5% cut") { money(income) } }
                    if let profit = craft.profit {
                        stat(profit < 0 ? "Loss" : "Profit") {
                            MoneyText(copper: abs(profit), font: .subheadline.bold(), color: profit < 0 ? Theme.bad : Theme.good)
                        }
                        if let margin = craft.margin {
                            stat("Margin") {
                                Text(Crafts.marginText(margin))
                                    .font(.subheadline.weight(.semibold))
                                    .monospacedDigit()
                                    .foregroundStyle(profit < 0 ? Theme.bad : Theme.good)
                            }
                        }
                    }
                }
                if model.isWaitingForPrices {
                    note("Loading prices…")
                } else if craft.state == .noSale {
                    note("No sale price to trust right now.")
                } else if craft.state == .missing {
                    note("A material isn't for sale right now.")
                }
                if let cooldown = recipe.cooldown {
                    note("Can be made once every \(Crafts.cooldownText(cooldown)).")
                }
            }
            .padding(14)
        }
    }

    /// "Alchemy · skill 250 · makes 2 to 4"
    private func headline(_ recipe: Recipe) -> String {
        var parts = [model.recipes?.profession(recipe.profession)?.name, "skill \(recipe.skill)"].compactMap { $0 }
        if recipe.makes != [1, 1] { parts.append("makes \(Crafts.makesText(recipe))") }
        return parts.joined(separator: " · ")
    }

    private func money(_ copper: Copper?) -> some View {
        MoneyText(copper: copper, font: .subheadline.weight(.semibold))
    }

    private func stat<Value: View>(_ label: String, @ViewBuilder value: () -> Value) -> some View {
        HStack {
            Text(label).font(.subheadline).foregroundStyle(Theme.muted)
            Spacer(minLength: 8)
            value()
        }
        .accessibilityElement(children: .combine)
    }

    private func note(_ text: String) -> some View {
        Text(text)
            .font(.footnote)
            .foregroundStyle(Theme.text)
            .fixedSize(horizontal: false, vertical: true)
    }

    // MARK: - Materials

    private func materialsPanel(_ craft: Craft) -> some View {
        GlassPanel {
            VStack(spacing: 0) {
                SectionHeading(title: "Materials")
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                ForEach(Array(craft.materials.enumerated()), id: \.offset) { index, material in
                    if index > 0 { RowDivider() }
                    ItemRow(itemID: material.item) {
                        if let each = material.each {
                            let source = material.from == .vendor ? "from a vendor" : "on the auction house"
                            // A dear material's price leaves no room for where it's bought; that goes on a line of its own.
                            ViewThatFits(in: .horizontal) {
                                PriceLine(label: "\(material.count) ×", copper: each, suffix: source, short: false)
                                    .minimumScaleFactor(1)
                                    .fixedSize()
                                VStack(alignment: .leading, spacing: 2) {
                                    PriceLine(label: "\(material.count) ×", copper: each, short: false)
                                    Text(source).font(.caption).foregroundStyle(Theme.muted)
                                }
                            }
                        } else {
                            Text("\(material.count) × · Not for sale right now").font(.caption).foregroundStyle(Theme.muted)
                        }
                    } trailing: {
                        if let total = material.total {
                            MoneyText(copper: total, short: true, font: .subheadline.weight(.semibold))
                        } else {
                            Text("—").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.muted).accessibilityHidden(true)
                        }
                    }
                }
            }
        }
    }

    // MARK: - Learning it

    private func learnPanel(_ recipe: Recipe) -> some View {
        GlassPanel {
            VStack(spacing: 0) {
                SectionHeading(title: "How you learn it")
                    .padding(.horizontal, 14)
                    .padding(.top, 12)
                if let scroll = recipe.recipe {
                    ItemRow(itemID: scroll) {
                        if model.price(scroll) == nil {
                            Text("Not listed right now").font(.caption).foregroundStyle(Theme.muted)
                        } else {
                            Text("Cheapest listing").font(.caption).foregroundStyle(Theme.muted)
                        }
                    } trailing: {
                        if let price = model.price(scroll) {
                            MoneyText(copper: price.min, short: true, font: .subheadline.weight(.semibold))
                        }
                    }
                    Text("The recipe's price isn't counted in the profit.")
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 14)
                        .padding(.bottom, 12)
                } else {
                    Text("Taught by a profession trainer.")
                        .font(.subheadline)
                        .foregroundStyle(Theme.text)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 12)
                }
            }
        }
    }
}

/// "+2g 35s" in green for a profit, "−55s" in red for a loss.
private struct SignedMoney: View {
    let copper: Copper
    var font: Font = .subheadline.weight(.semibold)

    var body: some View {
        let isLoss = jsRound(copper) < 0
        HStack(spacing: 1) {
            // A loss carries its own minus sign.
            if !isLoss { Text("+").font(font).foregroundStyle(Theme.good) }
            MoneyText(copper: copper, short: true, font: font, color: isLoss ? Theme.bad : Theme.good)
        }
    }
}
