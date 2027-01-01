// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
// The settings menu as a Liquid Glass view inside the game window. Java drives it through the four C functions at the end.
// In-process, macOS gives system controls the look of Java's SDK. Never call exit() here: it would end the game.
import AppKit
import FoundationModels
import SwiftUI

struct Setting: Decodable, Identifiable {
    let section, key, label, unit, help: String
    let min, max, def, value: Int
    let names: [String]?
    var id: String { key }
}

struct Candidate: Decodable { let key, cost: String; let boost: Bool }

struct Snapshot: Decodable {
    let emergency: String
    let ask: Bool
    let settings: [Setting]
    let preset: String
    let advisable: [Candidate]
    let icon: String
    let about: [[String]]
}

/// Asks Apple's on-device model what to switch off, or with `boost` which optimizations to switch on. The schema only lets it answer with keys from the list.
func advise(boost: Bool, preset: String, candidates all: [Candidate], labels: [String: String]) async throws -> [String] {
    let candidates = all.filter { $0.boost == boost }
    if candidates.isEmpty { return [] }
    var size = 0
    sysctlbyname("machdep.cpu.brand_string", nil, &size, nil, 0)
    var chip = [CChar](repeating: 0, count: max(size, 1))
    sysctlbyname("machdep.cpu.brand_string", &chip, &size, nil, 0)
    let gb = ProcessInfo.processInfo.physicalMemory >> 30
    let list = candidates.map { "\($0.key): \(labels[$0.key] ?? $0.key), \(boost ? "" : "GPU cost ")\($0.cost)" }.joined(separator: "\n")
    let key = DynamicGenerationSchema(name: "Key", anyOf: candidates.map(\.key))
    let schema = try GenerationSchema(root: DynamicGenerationSchema(arrayOf: key, maximumElements: 3), dependencies: [])
    let session = LanguageModelSession(instructions: boost
        ? "You tune a Minecraft ray tracing mod for frame rate. Pick the optimizations to switch on: the ones that help this Mac most for the least drawback."
        : "You tune a Minecraft ray tracing mod for frame rate. Pick the effects to switch off: costly ones first, more on a weaker Mac. Pick none if the Mac is strong.")
    let answer = try await session.respond(to: "Mac: \(String(cString: chip)), \(gb) GB memory. Preset: \(preset).\n\(boost ? "Optimizations that are off" : "Effects that are on"):\n\(list)",
                                           schema: schema, options: GenerationOptions(sampling: .greedy))
    return Array(Set(try answer.content.value([String].self))).sorted()
}

@Observable final class Model {
    var emergency = "OFF"
    var ask = false  // only the recommended or manual question
    var preset = ""
    var advisable: [Candidate] = []
    var icon: NSImage?
    var about: [[String]] = []
    var thinking = false  // the on-device model is answering
    var settings: [Setting] = []
    var values: [String: Int] = [:]
    var section = "General"
    var query = ""
    var picked: String?  // the search result that was clicked
    var opened: String?  // the drop-down that was just opened
    var events: [String] = []  // clicks Java has not polled yet

    var sections: [String] { settings.map(\.section).reduce(into: []) { if $0.last != $1 { $0.append($1) } } + ["About"] }

    var found: [(section: String, settings: [Setting])] {
        sections.compactMap { name in
            let hits = settings.filter { s in
                s.section == name && [s.label, s.section, s.help].contains { $0.localizedCaseInsensitiveContains(query) }
            }
            return hits.isEmpty ? nil : (name, hits)
        }
    }

    func load(_ json: String) -> Bool {
        guard let new = try? JSONDecoder().decode(Snapshot.self, from: Data(json.utf8)) else { return false }
        emergency = new.emergency
        ask = new.ask
        preset = new.preset
        advisable = new.advisable
        about = new.about
        if icon == nil { icon = NSImage(contentsOfFile: new.icon) }
        settings = new.settings
        values = Dictionary(uniqueKeysWithValues: new.settings.map { ($0.key, $0.value) })
        return true
    }

    func set(_ key: String, _ value: Int) {
        if values[key] == value { return }
        values[key] = value
        send("\(key)=\(value)")
    }

    func send(_ line: String) { events.append(line) }

    /// Sends "recommend=..." then "done"; "?" when the model fails or takes over 15 s, so the preset still applies.
    @MainActor func recommend() {
        thinking = true
        let labels = Dictionary(uniqueKeysWithValues: settings.map { ($0.key, $0.label) })
        let finish: @MainActor (String) -> Void = { [self] off in
            if !thinking { return }
            thinking = false
            send("recommend=\(off)")
            send("done")
        }
        let work = Task { @MainActor in
            do {
                var picked: [String] = []
                for boost in [false, true] { picked += try await advise(boost: boost, preset: preset, candidates: advisable, labels: labels) }
                finish(picked.joined(separator: ","))
            }
            catch { finish("?") }
        }
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(15))
            work.cancel()
            finish("?")
        }
    }
}

/// A glass button whose glass reshapes into its menu and back.
struct MorphMenu: View {
    let title: String
    let names: [String]
    @Binding var value: Int
    var onOpen: () -> Void = {}
    @State private var open = false
    @Namespace private var glass

    var body: some View {
        GlassEffectContainer {
            if open {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(names.indices, id: \.self) { i in
                        Button { value = i; toggle() } label: {
                            Text(names[i]).frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 12).padding(.vertical, 5)
                                .background { if value == i { Capsule().fill(Color.accentColor) } }
                                .contentShape(.capsule)
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(value == i ? .isSelected : [])
                    }
                }
                .padding(6).frame(width: 190)
                .glassEffect(.regular, in: .rect(cornerRadius: 18))
                .glassEffectID("menu", in: glass)
                .onExitCommand { toggle() }
            } else {
                Button(action: toggle) {
                    Text(names[value]).padding(.horizontal, 14).padding(.vertical, 6).contentShape(.capsule)
                }
                .buttonStyle(.plain)
                .glassEffect(.regular.interactive(), in: .capsule)
                .glassEffectID("menu", in: glass)
                .accessibilityLabel("\(title), \(names[value])")
            }
        }
    }

    private func toggle() {
        withAnimation(.bouncy(duration: 0.35)) { open.toggle() }
        if open { onOpen() }
    }
}

struct Row: View {
    let s: Setting
    let model: Model

    var body: some View {
        let value = Binding(get: { model.values[s.key] ?? s.value }, set: { model.set(s.key, $0) })
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(s.label)
                if !s.help.isEmpty { Text(s.help).font(.subheadline).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true) }
            }
            Spacer(minLength: 8)
            // always laid out, so the control does not jump when it appears
            let changed = value.wrappedValue != s.def
            Button("Reset") { value.wrappedValue = s.def }
                .buttonStyle(.glass).controlSize(.small)
                .accessibilityLabel("Reset \(s.label)")
                .opacity(changed ? 1 : 0).disabled(!changed).accessibilityHidden(!changed)
            if let names = s.names {
                MorphMenu(title: s.label, names: names, value: value) { model.opened = s.key }
            } else if s.min == 0 && s.max == 1 {
                Toggle(s.label, isOn: Binding(get: { value.wrappedValue != 0 }, set: { value.wrappedValue = $0 ? 1 : 0 }))
                    .labelsHidden().toggleStyle(.switch)
            } else {
                Slider(value: Binding(get: { Double(value.wrappedValue) }, set: { value.wrappedValue = Int($0.rounded()) }),
                       in: Double(s.min)...Double(s.max)) { Text(s.label) }
                    .labelsHidden().frame(width: 170)
                Text("\(value.wrappedValue)\(s.unit)").monospacedDigit().frame(width: 80, alignment: .trailing)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 10)
        .frame(minHeight: 50)
        .glassEffect(.clear, in: .rect(cornerRadius: 18))
    }
}

struct About: View {
    let model: Model

    var body: some View {
        VStack(spacing: 12) {
            if let icon = model.icon {
                Image(nsImage: icon).resizable().frame(width: 96, height: 96).accessibilityLabel("MetalRTS icon")
            }
            ForEach(model.about, id: \.self) { line in
                LabeledContent(line[0], value: line[1]).textSelection(.enabled)
            }
        }
        .padding(20).frame(maxWidth: .infinity)
        .glassEffect(.clear, in: .rect(cornerRadius: 18))
    }
}

struct ModeChooser: View {
    let model: Model
    let done: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Text("How should MetalRTS run?").font(.title2.bold()).accessibilityAddTraits(.isHeader)
            Text("Recommended picks the preset for your Mac's chip and memory, then asks Apple's on-device model what to turn off and which optimizations to turn on. Manual leaves your settings as they are.")
                .foregroundStyle(.secondary).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            if model.thinking {
                ProgressView("Asking the on-device model…")
            } else {
                GlassEffectContainer(spacing: 4) {
                    HStack(spacing: 12) {
                        Button { model.recommend() } label: { Text("Recommended").frame(maxWidth: .infinity) }.buttonStyle(.glassProminent)
                        Button(action: done) { Text("Manual").frame(maxWidth: .infinity) }.buttonStyle(.glass)
                    }
                    .controlSize(.extraLarge)
                }
            }
        }
        .padding(24).frame(maxWidth: 440)
        .background { SeeThrough() }
    }
}

/// The panel's backing: Apple's clear Liquid Glass over the game.
struct SeeThrough: NSViewRepresentable {
    func makeNSView(context: Context) -> NSGlassEffectView {
        let view = NSGlassEffectView()
        view.style = .clear
        view.cornerRadius = 26
        view.tintColor = NSColor.black.withAlphaComponent(0.1)  // keeps white text readable over a bright sky
        return view
    }
    func updateNSView(_ view: NSGlassEffectView, context: Context) {}
}

struct SettingsView: View {
    @Bindable var model: Model
    let done: () -> Void

    var body: some View {
        GeometryReader { g in
            Group {
                if model.ask {
                    ModeChooser(model: model, done: done).frame(maxWidth: min(g.size.width - 40, 440))
                } else {
                    menu.frame(width: min(g.size.width - 40, 760), height: min(g.size.height - 40, 520))
                }
            }
            .frame(width: g.size.width, height: g.size.height)
        }
        .environment(\.controlActiveState, .key)
        .buttonBorderShape(.capsule)  // an old-SDK process would draw rounded rectangles
    }

    @ViewBuilder private var menu: some View {
        // searching shows every hit until one is clicked, then that hit's whole category
        let all = !model.query.isEmpty && model.picked == nil
        let groups = all ? model.found : [(section: model.section, settings: model.settings.filter { $0.section == model.section })]
        HStack(spacing: 0) {
          VStack(spacing: 0) {
            TextField("Search", text: $model.query).textFieldStyle(.roundedBorder).padding(10)
            List(selection: Binding(get: { model.query.isEmpty ? model.section : model.picked }, set: { select($0) })) {
                if model.query.isEmpty {
                    ForEach(model.sections, id: \.self) { Text($0).tag($0) }
                } else {
                    // results read "category, then the setting under it"
                    ForEach(model.found, id: \.section) { group in
                        Section(group.section) { ForEach(group.settings) { Text($0.label).tag($0.key) } }
                    }
                }
            }
            .id(model.query)  // a fresh table per search: AppKit crashes diffing flat rows into sections
            .listStyle(.sidebar)
            .scrollContentBackground(.hidden)
            .safeAreaBar(edge: .bottom) {
                Button(role: model.emergency == "OFF" ? nil : .destructive) { model.send("emergency") } label: {
                    Text("Emergency Mode: \(model.emergency.capitalized)").frame(maxWidth: .infinity)
                }
                .buttonStyle(.glass).controlSize(.large).padding(10)
            }
          }
          .frame(width: 215)
          Divider()
            ScrollViewReader { scroll in
                ScrollView {
                    GlassEffectContainer(spacing: 4) {  // spacing below the stack's, so cards stay separate
                        LazyVStack(alignment: .leading, spacing: 8) {
                            ForEach(groups, id: \.section) { group in
                                if all { Text(group.section).font(.headline).foregroundStyle(.secondary).padding(.horizontal, 8).padding(.top, 6) }
                                ForEach(group.settings) { Row(s: $0, model: model).id($0.key) }
                                if group.section == "About" { About(model: model) }
                            }
                        }
                        .padding(.horizontal, 16).padding(.vertical, 6)
                    }
                }
                .scrollEdgeEffectStyle(.soft, for: .all)
                .overlay { if groups.isEmpty { Text("No results for \"\(model.query)\"").foregroundStyle(.secondary) } }
                .onChange(of: model.opened) { _, key in
                    // a menu near the bottom grows out of view: bring its row back
                    if let key { DispatchQueue.main.async { withAnimation { scroll.scrollTo(key) }; model.opened = nil } }
                }
                .onChange(of: model.picked) { _, key in
                    if let key { DispatchQueue.main.async { withAnimation { scroll.scrollTo(key, anchor: .center) } } }
                }
            }
            .id(all ? "search" : model.section)  // a new page starts at the top
            .safeAreaBar(edge: .bottom) {
                HStack {
                    Text("I or Esc closes · Y toggles ray tracing").font(.caption).foregroundStyle(.secondary)
                    Spacer()
                    Button("Done", action: done).buttonStyle(.glassProminent).controlSize(.large)
                }
                .padding(12)
            }
            // outside the page's id, so one bubble lives on and reshapes as its text changes
            .safeAreaBar(edge: .top) {
                let title = all ? "Search" : model.section
                Text(title).font(.title3.bold()).accessibilityAddTraits(.isHeader)
                    .contentTransition(.interpolate)
                    .padding(.horizontal, 20).padding(.vertical, 9)
                    .glassEffect(.regular, in: .capsule)
                    .animation(.bouncy(duration: 0.45), value: title)
                    .padding(.top, 10).padding(.bottom, 6)
                    .frame(maxWidth: .infinity)
            }
        }
        .background { SeeThrough() }  // one backing for the whole panel
        .clipShape(.rect(cornerRadius: 26))
        .onChange(of: model.query) { model.picked = nil }
    }

    private func select(_ tag: String?) {
        guard let tag else { return }
        if model.query.isEmpty {
            model.section = tag
        } else if let hit = model.settings.first(where: { $0.key == tag }) {
            model.section = hit.section
            model.picked = tag
        }
    }
}

/// Lets the first click on an unfocused window act, not only focus it.
private final class FirstClickHost<Content: View>: NSHostingView<Content> {
    override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }
}

// Everything below runs on the main thread: with -XstartOnFirstThread that is the game's render thread.
@MainActor private enum Overlay {
    static var model = Model()
    static var view: NSView?
    static var monitor: Any?
    static var responder: NSResponder?

    static func open(_ json: String) -> Bool {
        if view != nil { return model.load(json) }
        guard let window = NSApp?.mainWindow ?? NSApp?.windows.first(where: { $0.isVisible }),
              let content = window.contentView else { return false }
        model = Model()
        if !model.load(json) { return false }
        let host = FirstClickHost(rootView: SettingsView(model: model) { model.send("done") })
        host.sizingOptions = []
        host.appearance = NSAppearance(named: .darkAqua)
        host.frame = content.bounds
        host.autoresizingMask = [.width, .height]
        responder = window.firstResponder
        content.addSubview(host)
        view = host
        monitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { event in
            let code = event.keyCode, key = event.charactersIgnoringModifiers?.lowercased(), held = event.isARepeat
            let plain = event.modifierFlags.intersection([.command, .control, .option]).isEmpty
            let used = MainActor.assumeIsolated { key_(code, key, plain: plain, held: held) }
            return used ? nil : event
        }
        return true
    }

    /// True when the menu took the key.
    static func key_(_ code: UInt16, _ key: String?, plain: Bool, held: Bool) -> Bool {
        guard plain, let window = view?.window, window.isKeyWindow else { return false }
        if window.firstResponder is NSText {  // typing in search: I and Y are letters, Esc leaves the field
            if code != 53 { return false }
            model.query = ""
            window.makeFirstResponder(responder)
            return true
        }
        if code != 53 && key != "i" && key != "y" { return false }
        if !held {  // a held key acts once
            if key == "y" { model.set("enabled", model.values["enabled"] == 0 ? 1 : 0) } else { model.send("done") }
        }
        return true
    }

    static func close() {
        if let monitor { NSEvent.removeMonitor(monitor) }
        monitor = nil
        let window = view?.window
        view?.removeFromSuperview()
        view = nil
        window?.makeFirstResponder(responder)
    }
}

@_cdecl("mrtui_open") public func mrtuiOpen(_ json: UnsafePointer<CChar>) -> Bool {
    if !Thread.isMainThread { return false }
    let text = String(cString: json)
    return MainActor.assumeIsolated { Overlay.open(text) }
}

@_cdecl("mrtui_update") public func mrtuiUpdate(_ json: UnsafePointer<CChar>) {
    let text = String(cString: json)
    MainActor.assumeIsolated { _ = Overlay.model.load(text) }
}

/// Writes what was clicked since the last call, one per line. What does not fit waits for the next call.
@_cdecl("mrtui_poll") public func mrtuiPoll(_ buffer: UnsafeMutablePointer<CChar>, _ capacity: Int) {
    MainActor.assumeIsolated {
        var out = ""
        while let next = Overlay.model.events.first, out.utf8.count + next.utf8.count + 1 < capacity {
            out += next + "\n"
            Overlay.model.events.removeFirst()
        }
        _ = out.withCString { strlcpy(buffer, $0, capacity) }
    }
}

@_cdecl("mrtui_close") public func mrtuiClose() {
    MainActor.assumeIsolated { Overlay.close() }
}
