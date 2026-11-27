import AppKit

let folder = CommandLine.arguments.dropFirst().first ?? "app/src/main/res/drawable-nodpi"
try FileManager.default.createDirectory(atPath: folder, withIntermediateDirectories: true)
func render(name: String, size: NSSize, banner: Bool, launcher: Bool = false) throws {
    let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size.width), pixelsHigh: Int(size.height), bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: bitmap)!
    if launcher { NSColor(deviceRed: 90.0 / 255, green: 90.0 / 255, blue: 90.0 / 255, alpha: 1).setFill(); NSBezierPath(rect: NSRect(origin: .zero, size: size)).fill() }
    else { NSGradient(starting: NSColor(calibratedRed: 0.12, green: 0.15, blue: 0.21, alpha: 1), ending: NSColor(calibratedRed: 0.025, green: 0.03, blue: 0.045, alpha: 1))!.draw(in: NSBezierPath(rect: NSRect(origin: .zero, size: size)), angle: -30) }
    let text = NSAttributedString(string: "Yoink", attributes: [.font: NSFont.systemFont(ofSize: launcher ? 110 : 146, weight: .bold), .foregroundColor: NSColor.white, .kern: launcher ? -3.5 : -5])
    let logoWidth: CGFloat = launcher ? 160 : 213, logoHeight: CGFloat = launcher ? 175 : 231, gap: CGFloat = launcher ? 25 : 58
    let groupWidth = logoWidth + gap + text.size().width
    let origin = banner ? NSPoint(x: (size.width - groupWidth) / 2, y: (size.height - logoHeight) / 2) : NSPoint(x: 153, y: 144)
    let scale: CGFloat = launcher ? 2.5 : banner ? 3.3 : 3.5
    for (x,y,color) in [(2.0,28.0,NSColor(calibratedRed:0.28,green:0.46,blue:0.96,alpha:1)),(22.0,12.0,NSColor(calibratedRed:0.94,green:0.33,blue:0.50,alpha:0.87)),(0.0,0.0,NSColor(calibratedRed:0.25,green:0.85,blue:0.60,alpha:0.85))] {
        color.setFill()
        NSBezierPath(ovalIn: NSRect(x:origin.x+x*scale,y:origin.y+y*scale,width:42*scale,height:42*scale)).fill()
    }
    if banner {
        text.draw(at: NSPoint(x: origin.x + logoWidth + gap, y: (size.height - text.size().height) / 2))
    }
    NSGraphicsContext.restoreGraphicsState()
    try bitmap.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
}
// Fire OS uses the launcher icon for sideloaded apps; supply a full 16:9 tile.
try render(name: "yoink_banner", size: NSSize(width: 1280, height: 720), banner: true)
try render(name: "yoink_icon", size: NSSize(width: 512, height: 512), banner: false)

// Fire OS constrains sideloaded icons to a square, with grey side gutters.
// Match that background and use large central artwork, with no extra inset.
try render(name: "yoink_launcher", size: NSSize(width: 512, height: 512), banner: true, launcher: true)
