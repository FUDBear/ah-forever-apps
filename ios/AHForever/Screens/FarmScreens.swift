import SwiftUI

struct FarmsScreen: View {
    @Environment(AppModel.self) private var model
    @State private var grouping = FarmGrouping.zone

    var body: some View {
        let sections = FarmCatalog.sections(model.farms, by: grouping)
        ScreenScaffold(title: "Farms", scene: .farm, showsBack: true, accessory: AnyView(menu)) {
            if grouping != .zone {
                FilterSummary(text: "Grouped by \(grouping.title.lowercased())", actionTitle: "Reset") { grouping = .zone }
            }
            ForEach(sections) { section in
                GlassPanel {
                    VStack(spacing: 0) {
                        SectionHeading(title: section.title)
                            .padding(.horizontal, 14)
                            .padding(.top, 12)
                        ForEach(Array(section.farms.enumerated()), id: \.element.id) { index, farm in
                            if index > 0 { RowDivider() }
                            row(farm, isLast: index == section.farms.count - 1)
                        }
                    }
                }
            }
        }
    }

    /// Zone, level or profession, from the "•••" button opposite Back.
    private var menu: some View {
        GlassMenuButton(label: "Farm options", isActive: grouping != .zone) {
            Picker("Group by", selection: $grouping) {
                ForEach(FarmGrouping.allCases, id: \.self) { Text("By \($0.title.lowercased())").tag($0) }
            }
            .pickerStyle(.inline)
        }
        .sensoryFeedback(.selection, trigger: grouping)
    }

    private func row(_ farm: Farm, isLast: Bool) -> some View {
        NavigationLink(value: Route.farm(farm.id)) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(grouping == .zone ? farm.displayTitle : farm.displayZone)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(Theme.text)
                        .lineLimit(2)
                    let subtitle = subtitle(farm)
                    if !subtitle.isEmpty {
                        Text(subtitle)
                            .font(.caption)
                            .foregroundStyle(Theme.muted)
                            .lineLimit(1)
                    }
                }
                // A long name reaches the faded edge of the picture.
                .shadow(color: .black.opacity(farm.hasRowArt ? 0.8 : 0), radius: 2, y: 1)
                Spacer(minLength: 8)
                Group {
                    if let level = farm.levelValue {
                        Text("\(level)+")
                            .font(.subheadline.weight(.heavy))
                            .monospacedDigit()
                            .foregroundStyle(Theme.gold)
                            .accessibilityLabel("Level \(level) and up")
                    }
                    Image(systemName: "chevron.right").font(.caption.weight(.semibold)).foregroundStyle(Theme.gold)
                }
                // Keeps the number readable over a picture.
                .shadow(color: .black.opacity(farm.hasRowArt ? 0.9 : 0), radius: 3, y: 1)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .contentShape(.rect)
            .accessibilityElement(children: .combine)
            // Wider than under "Best farms", so the face sits clear of the level number and the chevron.
            .background { FarmRowBanner(farm: farm, isLast: isLast, width: 0.72, fadeFrom: 0.3) }
        }
        .buttonStyle(.tapPlain)
    }

    private func subtitle(_ farm: Farm) -> String {
        let primary = grouping == .zone ? farm.displayTitle : farm.displayZone
        // The first detail that doesn't just repeat the row's name.
        let candidates = grouping == .zone
            ? [farm.displayCategory, farm.mapLabel]
            : [farm.displayTitle, farm.displayCategory, farm.mapLabel]
        var parts = Array(candidates.first { $0.caseInsensitiveCompare(primary) != .orderedSame }.map { [$0] } ?? [])
        if let faction = farm.faction?.components(separatedBy: " (").first { parts.append(faction) }
        return parts.joined(separator: " · ")
    }
}

/// One farm: where it is, in words and rough coordinates, what to kill there and what it drops.
struct FarmScreen: View {
    @Environment(AppModel.self) private var model
    let farmID: String

    var body: some View {
        if let farm = model.farms.first(where: { $0.id == farmID }) {
            ScreenScaffold(title: farm.displayZone, scene: .farm, showsBack: true) {
                details(farm)
            }
        } else {
            ScreenScaffold(title: "Farm", scene: .farm, showsBack: true) {
                GlassPanel { PanelNote(title: "Farm not found", message: "This farm is no longer in the list.") }
            }
        }
    }

    private func details(_ farm: Farm) -> some View {
        let loot = FarmLoot.rows(for: farm, index: model.lootIndex)
        let zoneArt = farm.zonePicture
        return GlassPanel {
            VStack(alignment: .leading, spacing: 12) {
                header(farm, overPicture: zoneArt != nil)
                GoldDivider()
                purpose(farm, loot)
                earnings(farm)
                if !farm.professionNames.isEmpty { professions(farm) }
                where_(farm)
                if !farm.mobs.isEmpty { mobs(farm) }
                if !loot.isEmpty { lootList(loot) }
                if model.farmDrops?.farms[farm.id] == nil {
                    Text("No gold-per-hour estimate for this farm: a steady pace of kills doesn't describe it.")
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity)
                        .multilineTextAlignment(.center)
                }
            }
            .padding(.horizontal, 16)
            // With a picture of the zone, the title starts lower, over the part where the picture fades out.
            .padding(.top, zoneArt == nil ? 14 : FarmZoneHeader.titleOffset)
            .padding(.bottom, 18)
            .background(alignment: .top) {
                if let zoneArt { FarmZoneHeader(image: zoneArt) }
            }
        }
    }

    /// The farm's title, with a picture of what it hunts beside it when the art kit has one.
    private func header(_ farm: Farm, overPicture: Bool) -> some View {
        HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 3) {
                Text(farm.displayTitle)
                    .font(Theme.cinzel(22, weight: .heavy, relativeTo: .title2))
                    .foregroundStyle(Theme.cream)
                    .accessibilityAddTraits(.isHeader)
                Text(summary(farm)).font(.footnote).foregroundStyle(overPicture ? Theme.cream : Theme.muted)
            }
            .shadow(color: .black.opacity(overPicture ? 0.9 : 0), radius: 3, y: 1)
            .frame(maxWidth: .infinity, alignment: .leading)
            if let image = farm.mobArtName.flatMap(Art.init(rawValue:))?.image {
                Image(uiImage: image)
                    .resizable()
                    .interpolation(.high)
                    .scaledToFit()
                    .frame(width: 120, height: 120)
                    .shadow(color: .black.opacity(0.45), radius: 6, y: 3)
                    .accessibilityHidden(true)
            }
        }
    }

    private func summary(_ farm: Farm) -> String {
        var parts = [farm.displayZone]
        if let level = farm.levelValue { parts.append("Lvl \(level)+") }
        if let faction = farm.faction?.components(separatedBy: " (").first { parts.append(faction) }
        return parts.joined(separator: " · ")
    }

    /// What the farm is and what it pays out, in a few plain sentences, ending with its best seller today.
    @ViewBuilder private func purpose(_ farm: Farm, _ loot: [FarmLootRow]) -> some View {
        let listed = loot.compactMap { row in
            row.itemID.flatMap(model.price).map { (name: row.name, price: $0.min) }
        }
        let sentences = FarmPurpose.sentences(for: farm) + [FarmPurpose.bestSeller(listed)].compactMap { $0 }
        if !sentences.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                subheading("What it's for")
                Text(sentences.joined(separator: " "))
                    .font(.footnote)
                    .foregroundStyle(Theme.text)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// The gold-per-hour estimate, what it assumes, and the farm's rare recipe if it has one.
    @ViewBuilder private func earnings(_ farm: Farm) -> some View {
        let price: (ItemID) -> Copper? = { FarmEarnings.sellPrice(model.price($0)) }
        if let file = model.farmDrops, let drops = file.farms[farm.id], model.snapshot != nil,
           let estimate = FarmEarnings.perHour(farm, in: file, price: price) {
            let skins = farm.professionNames.contains("Skinning")
            let perHour = FarmEarnings.rounded(estimate)
            VStack(alignment: .leading, spacing: 6) {
                subheading("Gold per hour")
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text("About").font(.subheadline).foregroundStyle(Theme.text)
                    MoneyText(copper: perHour, short: true, font: .title3.weight(.heavy))
                }
                .accessibilityElement(children: .combine)
                Text("An estimate: \(Int(file.killsPerHour)) kills an hour at today's prices\(skins ? ", skinning included" : ""). Your pace and luck will differ.")
                    .font(.caption)
                    .foregroundStyle(Theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
                // A recipe is quoted at its listing: there may only ever be one for sale.
                if let rare = FarmEarnings.rareFind(drops, price: { model.price($0)?.min }), let name = model.catalog[rare.item]?.name,
                   let money = MoneyParts(rare.price, short: true) {
                    Text("Not counted: \(name), about 1 in \(rare.oneIn) kills, \(money.text()) on the auction house.")
                        .font(.caption)
                        .foregroundStyle(Theme.text)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }

    private func professions(_ farm: Farm) -> some View {
        HStack(spacing: 6) {
            ForEach(farm.professionNames, id: \.self) { name in
                Text(name)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(Theme.cream)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .background(.black.opacity(0.3), in: .capsule)
                    .overlay(Capsule().strokeBorder(Theme.goldTrim.opacity(0.35), lineWidth: 1))
            }
        }
    }

    /// Each spot's rough coordinates and the guide's words for it, then any gathering route as coordinates.
    @ViewBuilder private func where_(_ farm: Farm) -> some View {
        let places = farm.places
        let routes = farm.routeLines
        if !places.isEmpty || !routes.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                subheading("Where")
                ForEach(Array(places.enumerated()), id: \.offset) { index, place in
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        if places.count > 1 {
                            Text("\(index + 1).").font(.footnote.weight(.semibold)).foregroundStyle(Theme.gold)
                        }
                        VStack(alignment: .leading, spacing: 1) {
                            if let coordinates = place.coordinatesLabel {
                                Text(coordinates)
                                    .font(.subheadline.weight(.semibold))
                                    .monospacedDigit()
                                    .foregroundStyle(Theme.gold)
                            }
                            if !place.desc.isEmpty {
                                Text(place.desc).font(.footnote).foregroundStyle(Theme.text)
                            }
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
                ForEach(routes, id: \.title) { route in
                    VStack(alignment: .leading, spacing: 1) {
                        Text(route.title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.gold)
                        Text(route.path).font(.footnote).monospacedDigit().foregroundStyle(Theme.text)
                    }
                    .accessibilityElement(children: .combine)
                }
                if places.contains(where: { $0.coordinates != nil }) || !routes.isEmpty {
                    Text("Coordinates are approximate. They are the zone's own map coordinates, as shown in game.")
                        .font(.caption)
                        .foregroundStyle(Theme.muted)
                }
            }
        }
    }

    private func mobs(_ farm: Farm) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            subheading("Mobs")
            Text(farm.mobs.map(\.name).joined(separator: " · "))
                .font(.footnote)
                .foregroundStyle(Theme.text)
        }
    }

    private func lootList(_ rows: [FarmLootRow]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            subheading("Loot")
            VStack(spacing: 0) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                    if index > 0 { RowDivider() }
                    lootRow(row)
                }
            }
            .background(.black.opacity(0.22), in: .rect(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(Theme.goldTrim.opacity(0.22), lineWidth: 1))
        }
    }

    @ViewBuilder private func lootRow(_ row: FarmLootRow) -> some View {
        if let id = row.itemID {
            let price = model.price(id)
            ItemRow(itemID: id) {
                if let vendor = row.vendor { PriceLine(label: "Vendor", copper: vendor, short: false) }
            } trailing: {
                if let price {
                    MoneyText(copper: price.min, short: true, font: .subheadline.weight(.semibold))
                } else {
                    Text("Not listed").font(.caption).foregroundStyle(Theme.muted)
                }
            }
        } else {
            HStack {
                Text(row.name).font(.subheadline).foregroundStyle(Theme.text)
                Spacer(minLength: 8)
                if let vendor = row.vendor { PriceLine(label: "Vendor", copper: vendor, short: false) }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 11)
            .accessibilityElement(children: .combine)
        }
    }

    private func subheading(_ title: String) -> some View {
        Text(title.uppercased())
            .font(Theme.cinzel(13))
            .tracking(1)
            .foregroundStyle(Theme.gold)
            .accessibilityAddTraits(.isHeader)
    }
}

/// The land a farm is in, across the top of its card: solid at the top and fading into the card towards the
/// title. The picture itself is a plain, opaque landscape; the fade is drawn here, so it always matches the card.
private struct FarmZoneHeader: View {
    let image: UIImage

    static let height: CGFloat = 196
    /// Where the card's contents start when the picture is there.
    static let titleOffset: CGFloat = 108

    var body: some View {
        Color.clear
            .frame(height: Self.height)
            .overlay {
                Image(uiImage: image).resizable().interpolation(.high).scaledToFill()
            }
            .clipped()
            // Darker towards the title, so the words stay readable over a bright picture.
            .overlay {
                LinearGradient(colors: [.clear, .black.opacity(0.45)], startPoint: UnitPoint(x: 0.5, y: 0.35), endPoint: .bottom)
            }
            .mask {
                LinearGradient(stops: [.init(color: .black, location: 0.45), .init(color: .clear, location: 1)],
                               startPoint: .top, endPoint: .bottom)
            }
            .clipShape(.rect(topLeadingRadius: 18, topTrailingRadius: 18))
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/// The picture behind a farm's row in a list: what the farm hunts, on the right of the row, fading into
/// the panel towards the farm's name and dimmed under the level number. Draws nothing until the picture has
/// been downloaded.
///
/// The left fifth of the picture (or more, see `fadeFrom`) is never drawn. Whatever the art has there (it should be transparent, and
/// older files have a plain dark edge) can't tint the row, so the row's colour can change without new art.
struct FarmRowBanner: View {
    let farm: Farm
    /// The last row sits in the panel's rounded bottom corner.
    let isLast: Bool
    /// How much of the row's width the picture takes, from the right.
    var width: CGFloat = 0.64
    /// How far across the picture it starts to show; it is fully there at 0.62.
    var fadeFrom: CGFloat = 0.2

    var body: some View {
        if let image = farm.rowPicture {
            GeometryReader { box in
                Image(uiImage: image)
                    .resizable()
                    .interpolation(.high)
                    .scaledToFill()
                    .frame(width: box.size.width * width, height: box.size.height)
                    .clipped()
                    .overlay {
                        LinearGradient(colors: [.clear, .black.opacity(0.5)], startPoint: UnitPoint(x: 0.6, y: 0.5), endPoint: .trailing)
                    }
                    .mask {
                        LinearGradient(stops: [.init(color: .clear, location: fadeFrom), .init(color: .black, location: 0.62)],
                                       startPoint: .leading, endPoint: .trailing)
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
            }
            .clipShape(.rect(bottomLeadingRadius: isLast ? 18 : 0, bottomTrailingRadius: isLast ? 18 : 0))
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}
