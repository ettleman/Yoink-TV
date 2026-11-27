import AppKit

let folder = CommandLine.arguments.dropFirst().first ?? "app/src/main/res/drawable"
func render(name: String, size: NSSize, banner: Bool) throws {
    let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size.width), pixelsHigh: Int(size.height), bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    let context = NSGraphicsContext(bitmapImageRep: bitmap)!
    NSGraphicsContext.saveGraphicsState(); NSGraphicsContext.current = context
    NSGradient(starting: NSColor(calibratedRed: 0.14, green: 0.17, blue: 0.23, alpha: 1), ending: NSColor(calibratedRed: 0.035, green: 0.045, blue: 0.065, alpha: 1))!.draw(in: NSBezierPath(rect: NSRect(origin: .zero, size: size)), angle: -30)
    let scale: CGFloat = banner ? 0.8 : 1.3
    let origin = banner ? NSPoint(x: 104, y: 95) : NSPoint(x: 23, y: 27)
    for (x,y,color) in [(0.0,16.0,NSColor(calibratedRed:0.28,green:0.46,blue:0.96,alpha:1)),(18.0,2.0,NSColor(calibratedRed:0.94,green:0.33,blue:0.50,alpha:0.87)),(-2.0,-8.0,NSColor(calibratedRed:0.25,green:0.85,blue:0.60,alpha:0.85))] {
        color.setFill(); NSBezierPath(ovalIn:NSRect(x:origin.x+x*scale,y:origin.y+y*scale,width:42*scale,height:42*scale)).fill()
    }
    if banner {
        let text = NSAttributedString(string:"Yoink",attributes:[.font:NSFont.systemFont(ofSize:39,weight:.bold),.foregroundColor:NSColor.white,.kern:-1.4])
        text.draw(at:NSPoint(x:166,y:94))
        let subtitle=NSAttributedString(string:"A title to watch.",attributes:[.font:NSFont.systemFont(ofSize:12,weight:.medium),.foregroundColor:NSColor(calibratedWhite:0.67,alpha:1)])
        subtitle.draw(at:NSPoint(x:116,y:58))
    }
    NSGraphicsContext.restoreGraphicsState()
    try bitmap.representation(using:.png,properties:[:])!.write(to:URL(fileURLWithPath:folder).appendingPathComponent(name+".png"))
}
try render(name:"yoink_banner",size:NSSize(width:320,height:180),banner:true)
try render(name:"yoink_icon",size:NSSize(width:108,height:108),banner:false)
