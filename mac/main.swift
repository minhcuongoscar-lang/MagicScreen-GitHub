import AppKit
import ServiceManagement

// Turns the phone's pinch into a real macOS magnify gesture.
//
// While two fingers pinch, the phone holds ⌃⌥⇧⌘ and turns the wheel: the wheel
// distance is |ln(zoom)| * 1000, and the right ⌘ is held as well to zoom out.
// (A direction key instead of the wheel's sign: macOS may flip that sign.)
// These scroll events are swallowed here and posted again as magnify events.
//
// While two fingers scroll sideways, the phone holds ⌃⌥⌘, plus the right ⌥ once
// the fingers are off and momentum goes on. Those scroll events get the phases a
// trackpad sends, which is what browsers need to swipe back and forward.

let countsPerE = 1000.0
let hyper: CGEventFlags = [.maskControl, .maskAlternate, .maskShift, .maskCommand]
let sideways: CGEventFlags = [.maskControl, .maskAlternate, .maskCommand]
let rightCommand: UInt64 = 0x10 // NX_DEVICERCMDKEYMASK
let rightOption: UInt64 = 0x40  // NX_DEVICERALTKEYMASK

let debug = UserDefaults.standard.bool(forKey: "debug")
func log(_ s: String) { if debug { FileHandle.standardError.write((s + "\n").data(using: .utf8)!) } }

final class Pinch {
    enum Phase: Int64 { case began = 1, changed = 2, ended = 4 }

    var tap: CFMachPort?
    private var held = false
    private var zoomOut = false
    private var active = false

    private enum Side { case none, fingers, coast }
    private var side = Side.none
    private var sideActive = false

    func handle(_ type: CGEventType, _ event: CGEvent) -> CGEvent? {
        switch type {
        case .tapDisabledByTimeout, .tapDisabledByUserInput:
            if let tap { CGEvent.tapEnable(tap: tap, enable: true) }
        case .flagsChanged:
            held = event.flags.isSuperset(of: hyper)
            zoomOut = event.flags.rawValue & rightCommand != 0
            if !held && active {
                active = false
                post(.ended, 0)
            }
            let next: Side = !event.flags.isSuperset(of: sideways) || event.flags.contains(.maskShift) ? .none
                : event.flags.rawValue & rightOption != 0 ? .coast : .fingers
            if next != side {
                endSide()
                side = next
            }
        case .scrollWheel where side != .none:
            mark(event, sideActive ? .changed : .began)
            sideActive = true
            if side == .fingers { postScrollGesture(event) }
        case .scrollWheel where held:
            let raw = event.getDoubleValueField(.scrollWheelEventRawDeltaAxis1)
            log("raw \(raw) accel \(event.getDoubleValueField(.scrollWheelEventAcceleratedDeltaAxis1)) "
                + "fixed \(event.getDoubleValueField(.scrollWheelEventFixedPtDeltaAxis1)) "
                + "point \(event.getIntegerValueField(.scrollWheelEventPointDeltaAxis1)) out \(zoomOut)")
            if !active {
                active = true
                post(.began, 0)
            }
            let amount = abs(raw) / countsPerE
            if amount > 0 { post(.changed, exp(zoomOut ? -amount : amount) - 1) }
            return nil
        default: break
        }
        return event
    }

    private func endSide() {
        guard sideActive else { return }
        sideActive = false
        guard let e = CGEvent(scrollWheelEvent2Source: nil, units: .pixel, wheelCount: 2, wheel1: 0, wheel2: 0, wheel3: 0)
        else { return }
        mark(e, .ended)
        e.post(tap: .cgSessionEventTap)
        if side == .fingers { postScrollGesture(e) }
    }

    /// Makes a wheel event look like a trackpad's: continuous, with a phase.
    private func mark(_ e: CGEvent, _ phase: Phase) {
        e.flags = []
        e.setIntegerValueField(.scrollWheelEventIsContinuous, value: 1)
        if side == .fingers {
            e.setIntegerValueField(.scrollWheelEventScrollPhase, value: phase.rawValue)
        } else { // momentum phases are numbered 1, 2, 3
            e.setIntegerValueField(.scrollWheelEventMomentumPhase, value: phase == .ended ? 3 : phase.rawValue)
        }
        log("side \(side) \(phase) x \(e.getIntegerValueField(.scrollWheelEventPointDeltaAxis2)) y \(e.getIntegerValueField(.scrollWheelEventPointDeltaAxis1))")
    }

    /// The gesture event that a trackpad sends along with each scroll event.
    private func postScrollGesture(_ scroll: CGEvent) {
        guard let e = CGEvent(source: nil) else { return }
        e.type = CGEventType(rawValue: 29)!
        e.setIntegerValueField(CGEventField(rawValue: 110)!, value: 6)
        e.setDoubleValueField(CGEventField(rawValue: 116)!, value: Double(scroll.getIntegerValueField(.scrollWheelEventPointDeltaAxis2)))
        e.setIntegerValueField(CGEventField(rawValue: 132)!, value: scroll.getIntegerValueField(.scrollWheelEventScrollPhase))
        e.flags = []
        e.post(tap: .cgSessionEventTap)
    }

    /// The same private fields that Mac Mouse Fix and similar tools use.
    private func post(_ phase: Phase, _ magnification: Double) {
        guard let e = CGEvent(source: nil) else { return }
        e.type = CGEventType(rawValue: 29)!                                          // gesture
        e.setIntegerValueField(CGEventField(rawValue: 110)!, value: 8)               // zoom
        e.setIntegerValueField(CGEventField(rawValue: 132)!, value: phase.rawValue)
        e.setDoubleValueField(CGEventField(rawValue: 113)!, value: magnification)
        e.flags = []                                                                 // not ⌃⌥⇧⌘ + pinch
        e.post(tap: .cgSessionEventTap)
        log("post \(phase) \(magnification)")
    }
}

final class App: NSObject, NSApplicationDelegate, NSMenuDelegate {
    private let pinch = Pinch()
    private var item: NSStatusItem!

    func applicationDidFinishLaunching(_: Notification) {
        item = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        item.button?.image = NSImage(systemSymbolName: "rectangle.and.hand.point.up.left",
                                     accessibilityDescription: "Magic Screen")
        let menu = NSMenu()
        menu.delegate = self
        item.menu = menu
        AXIsProcessTrustedWithOptions(["AXTrustedCheckOptionPrompt": true] as CFDictionary)
        start()
    }

    /// Retries until Accessibility is granted.
    private func start() {
        let mask: CGEventMask = 1 << CGEventType.flagsChanged.rawValue | 1 << CGEventType.scrollWheel.rawValue
        let tap = AXIsProcessTrusted() ? CGEvent.tapCreate(
            tap: .cgSessionEventTap, place: .headInsertEventTap, options: .defaultTap, eventsOfInterest: mask,
            callback: { _, type, event, me in
                let pinch = Unmanaged<Pinch>.fromOpaque(me!).takeUnretainedValue()
                return pinch.handle(type, event).map { Unmanaged.passUnretained($0) }
            },
            userInfo: Unmanaged.passUnretained(pinch).toOpaque()) : nil
        guard let tap else {
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { self.start() }
            return
        }
        pinch.tap = tap
        CFRunLoopAddSource(CFRunLoopGetMain(), CFMachPortCreateRunLoopSource(nil, tap, 0), .commonModes)
        log("ready")
    }

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        if pinch.tap != nil {
            menu.addItem(withTitle: "Active", action: nil, keyEquivalent: "")
        } else {
            menu.addItem(withTitle: "Allow Accessibility…", action: #selector(openPrivacy), keyEquivalent: "").target = self
        }
        menu.addItem(.separator())
        let login = menu.addItem(withTitle: "Open at Login", action: #selector(toggleLogin), keyEquivalent: "")
        login.target = self
        login.state = SMAppService.mainApp.status == .enabled ? .on : .off
        menu.addItem(withTitle: "Quit", action: #selector(NSApplication.terminate), keyEquivalent: "q")
    }

    @objc private func openPrivacy() {
        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")!)
    }

    @objc private func toggleLogin() {
        do {
            if SMAppService.mainApp.status == .enabled { try SMAppService.mainApp.unregister() }
            else { try SMAppService.mainApp.register() }
        } catch { NSAlert(error: error).runModal() }
    }
}

let app = NSApplication.shared
let delegate = App()
app.delegate = delegate
app.run()
