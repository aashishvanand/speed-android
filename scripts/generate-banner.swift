#!/usr/bin/env swift
// Draws the Android TV launcher banner (320×180 dp, written at xhdpi) and the
// 512 px Play Store icon with CoreGraphics. The banner needs the app name as
// text, which a vector drawable can't carry. Same gauge and palette as
// speed-ios/scripts/generate-icons.swift.
//
//   swift scripts/generate-banner.swift
//
// Writes app/src/main/res/drawable-xhdpi/tv_banner.png and
// PlayStore/icon-512.png (PlayStore/ is gitignored).

import CoreGraphics
import CoreText
import Foundation
import ImageIO
import UniformTypeIdentifiers

func rgb(_ hex: UInt32, _ alpha: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: alpha)
}

let orangeTop = rgb(0xFF9A3C)
let orangeBottom = rgb(0xE5521B)
let white = rgb(0xFFFFFF)
let root = URL(fileURLWithPath: CommandLine.arguments[0]).deletingLastPathComponent().deletingLastPathComponent()

func makeContext(_ w: Int, _ h: Int) -> CGContext {
    let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
                        space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    ctx.interpolationQuality = .high
    ctx.setShouldAntialias(true)
    return ctx
}

func write(_ ctx: CGContext, to relativePath: String) {
    let url = root.appendingPathComponent(relativePath)
    try! FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
    let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(dest, ctx.makeImage()!, nil)
    precondition(CGImageDestinationFinalize(dest), "Couldn't write \(relativePath)")
    print("  \(relativePath)")
}

func fillGradient(_ ctx: CGContext, _ rect: CGRect) {
    let g = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: [orangeTop, orangeBottom] as CFArray, locations: [0, 1])!
    ctx.drawLinearGradient(g, start: CGPoint(x: rect.midX, y: rect.maxY), end: CGPoint(x: rect.midX, y: rect.minY), options: [])
}

func drawGauge(_ ctx: CGContext, center: CGPoint, radius r: CGFloat, color: CGColor, trackAlpha: CGFloat) {
    let start = CGFloat.pi * (7.0 / 6.0), end = CGFloat.pi * (-1.0 / 6.0)
    let sweep = start - end, level: CGFloat = 0.72
    let needleAngle = start - sweep * level
    ctx.saveGState()
    ctx.setLineCap(.round)
    ctx.setLineWidth(r * 0.17)
    ctx.setStrokeColor(color.copy(alpha: trackAlpha)!)
    ctx.addArc(center: center, radius: r, startAngle: start, endAngle: end, clockwise: true)
    ctx.strokePath()
    ctx.setStrokeColor(color)
    ctx.addArc(center: center, radius: r, startAngle: start, endAngle: needleAngle, clockwise: true)
    ctx.strokePath()
    ctx.setLineWidth(r * 0.045)
    for i in 0..<9 {
        let t = CGFloat(i) / 8, a = start - sweep * t
        ctx.setStrokeColor(color.copy(alpha: t <= level + 0.001 ? 0.95 : trackAlpha + 0.1)!)
        ctx.move(to: CGPoint(x: center.x + cos(a) * r * 0.66, y: center.y + sin(a) * r * 0.66))
        ctx.addLine(to: CGPoint(x: center.x + cos(a) * r * 0.76, y: center.y + sin(a) * r * 0.76))
        ctx.strokePath()
    }
    let tip = CGPoint(x: center.x + cos(needleAngle) * r * 0.86, y: center.y + sin(needleAngle) * r * 0.86)
    let perp = needleAngle + .pi / 2, half = r * 0.085
    ctx.setFillColor(color)
    ctx.move(to: tip)
    ctx.addLine(to: CGPoint(x: center.x + cos(perp) * half, y: center.y + sin(perp) * half))
    ctx.addLine(to: CGPoint(x: center.x - cos(perp) * half, y: center.y - sin(perp) * half))
    ctx.closePath()
    ctx.fillPath()
    ctx.fillEllipse(in: CGRect(x: center.x - r * 0.15, y: center.y - r * 0.15, width: r * 0.3, height: r * 0.3))
    ctx.restoreGState()
}

func drawText(_ ctx: CGContext, _ text: String, size: CGFloat, at origin: CGPoint) {
    let font = CTFontCreateWithName("Helvetica-Bold" as CFString, size, nil)
    let attrs: [NSAttributedString.Key: Any] = [NSAttributedString.Key(kCTFontAttributeName as String): font,
                                                NSAttributedString.Key(kCTForegroundColorAttributeName as String): white]
    let line = CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: attrs))
    ctx.textPosition = origin
    CTLineDraw(line, ctx)
}

// TV banner: 320×180 dp at xhdpi.
do {
    let w = 640, h = 360
    let ctx = makeContext(w, h)
    fillGradient(ctx, CGRect(x: 0, y: 0, width: w, height: h))
    drawGauge(ctx, center: CGPoint(x: 150, y: 172), radius: 82, color: white, trackAlpha: 0.32)
    drawText(ctx, "Edge", size: 76, at: CGPoint(x: 268, y: 186))
    drawText(ctx, "Speed", size: 76, at: CGPoint(x: 268, y: 106))
    write(ctx, to: "app/src/main/res/drawable-xhdpi/tv_banner.png")
}

// Play Store icon: 512 px, full bleed (Play applies its own mask).
do {
    let s = 512
    let ctx = makeContext(s, s)
    fillGradient(ctx, CGRect(x: 0, y: 0, width: s, height: s))
    drawGauge(ctx, center: CGPoint(x: 256, y: 240), radius: 154, color: white, trackAlpha: 0.32)
    write(ctx, to: "PlayStore/icon-512.png")
}
