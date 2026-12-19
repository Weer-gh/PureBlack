import AppKit
for size in [16,32,128,256,512] {
    for scale in [1,2] {
        let n = size * scale
        let rep = NSBitmapImageRep(bitmapDataPlanes:nil,pixelsWide:n,pixelsHigh:n,bitsPerSample:8,samplesPerPixel:4,hasAlpha:true,isPlanar:false,colorSpaceName:.deviceRGB,bytesPerRow:0,bitsPerPixel:0)!
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep:rep)
        let transform = NSAffineTransform()
        transform.scale(by:CGFloat(n)/1024)
        transform.concat()
        let box = NSBezierPath(roundedRect:NSRect(x:100,y:100,width:824,height:824),xRadius:184,yRadius:184)
        NSGradient(starting:NSColor(white:0.14,alpha:1),ending:.black)!.draw(in:box,angle:-75)
        NSColor.white.setFill()
        for (i,h) in [120,320,560,400,200].enumerated() {
            NSBezierPath(roundedRect:NSRect(x:285+i*100,y:512-h/2,width:54,height:h),xRadius:20,yRadius:20).fill()
        }
        let suffix = scale == 2 ? "@2x" : ""
        try rep.representation(using:.png,properties:[:])!.write(to:URL(fileURLWithPath:"build/SONIQ.iconset/icon_\(size)x\(size)\(suffix).png"))
    }
}
