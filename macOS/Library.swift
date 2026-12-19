import UniformTypeIdentifiers
import SwiftUI
import AVFoundation

struct Song: Identifiable {
    let url: URL
    var id: String { url.path }
    let title, artist, album, albumArtist, genre, quality: String
    let disc, number: Int
    let duration: Double
    let image: NSImage?
    var albumID: String { album.lowercased() + "\n" + albumArtist.lowercased() }
    init?(_ file: URL) {
        guard let audio = try? AVAudioFile(forReading: file), audio.length > 0 else { return nil }
        url = file
        let format = audio.fileFormat
        duration = Double(audio.length) / format.sampleRate
        let description = format.streamDescription.pointee
        let bits = description.mFormatID == kAudioFormatFLAC
            ? [0,16,20,24,32][Int(min(description.mFormatFlags,4))]
            : Int(description.mBitsPerChannel)
        quality = file.pathExtension.uppercased() + (bits > 0 ? " · \(bits) bit" : "") + String(format:" · %g kHz", format.sampleRate / 1000)
        let asset = AVURLAsset(url: file)
        let tags = asset.metadata + asset.commonMetadata
        func item(_ keys: String...) -> AVMetadataItem? {
            tags.first { keys.contains(String(describing: $0.key ?? "" as NSString).uppercased()) || keys.contains($0.commonKey?.rawValue.uppercased() ?? "") }
        }
        title = item("TITLE","TIT2")?.stringValue ?? file.deletingPathExtension().lastPathComponent
        artist = item("ARTIST","TPE1")?.stringValue ?? "—"
        album = item("ALBUM","ALBUMNAME","TALB")?.stringValue ?? file.deletingLastPathComponent().lastPathComponent
        albumArtist = item("ALBUMARTIST","TPE2","AART")?.stringValue ?? artist
        genre = item("GENRE","TCON","TYPE")?.stringValue ?? "—"
        disc = Int(item("DISCNUMBER","TPOS")?.stringValue?.prefix(while: { $0.isNumber }) ?? "") ?? 1
        number = Int(item("TRACKNUMBER","TRCK")?.stringValue?.prefix(while: { $0.isNumber }) ?? "") ?? 0
        if let data = item("ARTWORK","APIC","METADATA_BLOCK_PICTURE","COVR")?.dataValue,
           let src = CGImageSourceCreateWithData(data as CFData,nil),
           let thumb = CGImageSourceCreateThumbnailAtIndex(src,0,[kCGImageSourceCreateThumbnailFromImageAlways:true,kCGImageSourceThumbnailMaxPixelSize:560] as CFDictionary) {
            image = NSImage(cgImage: thumb,size:.zero)
        } else { image = nil }
    }
}

func clock(_ seconds: Double) -> String {
    String(format:"%d:%02d",Int(seconds)/60,Int(seconds)%60)
}

struct CollectionData: Codable {
    var files = [String]()
    var favorites = Set<String>()
    var lists = [String:[String]]()
}

class Library: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published var data = CollectionData() {
        didSet { UserDefaults.standard.set(try? JSONEncoder().encode(data),forKey:"collection") }
    }
    @Published var tracks = [Song]()
    @Published var loading = false
    @Published var error = ""
    @Published var queue = [Song]()
    @Published var index = 0
    @Published var playing = false
    @Published var looping = false
    @Published var shuffled = false
    @Published var volume = 0.75 { didSet { player?.volume = Float(volume) } }
    var player: AVAudioPlayer?
    var original = [Song]()
    var current: Song? { queue.indices.contains(index) ? queue[index] : nil }
    func restore() {
        guard tracks.isEmpty, !loading, let saved = UserDefaults.standard.data(forKey:"collection"),
              let info = try? JSONDecoder().decode(CollectionData.self,from:saved) else { return }
        data = info
        scan(info.files.map { URL(fileURLWithPath:$0) })
    }
    func choose() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = true
        panel.canChooseDirectories = true
        panel.allowedContentTypes = [.audio]
        if panel.runModal() == .OK { scan(panel.urls) }
    }
    func scan(_ urls:[URL]) {
        guard !loading else { return }
        loading = true
        let known = Set(tracks.map(\.id))
        DispatchQueue.global(qos:.userInitiated).async {
            var seen = known
            var found = [Song]()
            var failed = 0
            func read(_ u:URL) {
                let file = u.resolvingSymlinksInPath()
                guard ["flac","mp3","m4a","wav","aiff","aac"].contains(file.pathExtension.lowercased()),
                      seen.insert(file.path).inserted else { return }
                autoreleasepool {
                    if let song = Song(file) { found.append(song) } else { failed += 1 }
                }
            }
            for url in urls {
                if url.hasDirectoryPath, let dir = FileManager.default.enumerator(at:url,includingPropertiesForKeys:nil,options:[.skipsHiddenFiles,.skipsPackageDescendants]) {
                    for case let file as URL in dir { read(file) }
                } else { read(url) }
            }
            let results = found
            let skipped = failed
            DispatchQueue.main.async {
                self.tracks.append(contentsOf: results)
                let stored = Set(self.data.files)
                self.data.files.append(contentsOf:results.map(\.id).filter { !stored.contains($0) })
                self.loading = false
                if skipped > 0 { self.error = "⚠︎  \(skipped)  ·  " + tr("Unavailable audio files","Недоступные аудиофайлы") }
            }
        }
    }
    func favorite(_ s:Song) {
        if !data.favorites.insert(s.id).inserted { data.favorites.remove(s.id) }
    }
    func play(_ songs:[Song], _ song:Song) {
        original = songs
        queue = shuffled ? [song] + songs.filter{$0.id != song.id}.shuffled() : songs
        start(queue.firstIndex{$0.id == song.id} ?? 0)
    }
    func start(_ n:Int) {
        guard queue.indices.contains(n) else { return }
        player?.stop()
        player = nil
        playing = false
        index = n
        do {
            let audio = try AVAudioPlayer(contentsOf:queue[n].url)
            audio.delegate = self
            audio.volume = Float(volume)
            player = audio
            playing = audio.play()
            if !playing { error = queue[n].title }
        } catch { self.error = error.localizedDescription }
    }
    func toggle() {
        if playing { player?.pause(); playing = false }
        else if let audio = player { playing = audio.play() }
        else if current != nil { start(index) }
        else if let first = tracks.first { play(tracks,first) }
    }
    func step(_ delta:Int) {
        guard !queue.isEmpty else { return }
        start((index + delta + queue.count) % queue.count)
    }
    func shuffle() {
        shuffled.toggle()
        guard let song = current else { return }
        queue = shuffled ? [song] + original.filter{$0.id != song.id}.shuffled() : original
        index = queue.firstIndex{$0.id == song.id} ?? 0
    }
    func audioPlayerDidFinishPlaying(_ audio:AVAudioPlayer, successfully flag:Bool) {
        guard audio === player else { return }
        if index+1 < queue.count || looping { step(1) }
        else { playing = false; audio.currentTime = 0 }
    }
}
