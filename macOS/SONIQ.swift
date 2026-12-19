import SwiftUI
import AVKit

func tr(_ en:String,_ ru:String) -> String {
    UserDefaults.standard.bool(forKey:"ru") ? ru : en
}

@main struct SONIQ: App {
    @StateObject var library = Library()
    var body: some Scene {
        Window("SONIQ",id:"main") {
            Desktop(m:library)
                .frame(minWidth:980,minHeight:620)
                .preferredColorScheme(.dark)
                .onAppear { library.restore() }
        }
        .defaultSize(width:1210,height:755)
        .windowStyle(.hiddenTitleBar)
        .commands {
            CommandGroup(after:.newItem) {
                Button(tr("Import music…","Добавить музыку…")) { library.choose() }
                    .keyboardShortcut("o").disabled(library.loading)
            }
        }
    }
}

struct Routes:NSViewRepresentable {
    func makeNSView(context:Context) -> AVRoutePickerView { AVRoutePickerView() }
    func updateNSView(_ view:AVRoutePickerView, context:Context) {}
}

struct Cover: View {
    let song:Song?
    var body: some View {
        Color(white:0.105).aspectRatio(1,contentMode:.fit).overlay {
            if let img = song?.image { Image(nsImage:img).resizable().scaledToFill() }
            else { Image(systemName:"waveform").font(.title2).foregroundStyle(.secondary) }
        }.clipShape(RoundedRectangle(cornerRadius:8))
    }
}

struct Place:Equatable {
    var tab:Int
    var key:String?
}

struct Desktop: View {
    @ObservedObject var m:Library
    @AppStorage("ru") var ru = false
    @AppStorage("list") var list = false
    @State var page = Place(tab:0)
    @State var past = [Place]()
    @State var future = [Place]()
    @State var search = ""
    @FocusState var focused:Bool
    @State var sort = 0
    @State var fullQueue = false
    @State var creating = false
    @State var name = ""
    var labels:[String] {
        ru ? ["Альбомы","Исполнители","Треки","Жанры","Избранное","Настройки"] : ["Albums","Artists","Tracks","Genres","Favorites","Settings"]
    }
    let symbols = ["opticaldisc","person","music.note","square.stack.3d.up","heart","gearshape"]
    func go(_ p:Place) {
        if p != page { past.append(page); future = []; page = p }
        search = ""
    }
    func icon(_ symbol:String,_ action:@escaping ()->Void) -> some View {
        Button(action:action) { Image(systemName:symbol).frame(width:22,height:24).contentShape(Rectangle()) }
    }
    func nav(_ tab:Int,_ playlist:String? = nil) -> some View {
        let target = Place(tab:tab,key:playlist)
        return Button { go(target) } label: {
            HStack(spacing:11) {
                Image(systemName:playlist == nil ? symbols[tab] : "music.note.list").frame(width:20)
                Text(playlist ?? labels[tab]).lineLimit(1)
                Spacer()
            }.padding(.horizontal,10).frame(height:35).background(page.tab == tab && (playlist == nil || page.key == playlist) ? Color.white.opacity(0.15) : Color.clear,in:RoundedRectangle(cornerRadius:8)).contentShape(Rectangle())
        }
    }
    var sidebar:some View {
        VStack(alignment:.leading,spacing:4) {
            Label("SONIQ",systemImage:"waveform").font(.system(size:20,weight:.bold)).padding(8)
            HStack {
                Image(systemName:"magnifyingglass")
                TextField(tr("Search","Поиск"),text:$search).textFieldStyle(.plain).focused($focused)
                if search.isEmpty { Button("⌘ F") { focused = true }.keyboardShortcut("f") }
                else { Button("×") { search = "" } }
            }.foregroundStyle(.secondary).padding(8).background(.white.opacity(0.06),in:RoundedRectangle(cornerRadius:7)).padding(.vertical,10)
            ScrollView {
                VStack(alignment:.leading,spacing:2) {
                    Text(tr("Library","Библиотека")).foregroundStyle(.secondary).font(.headline).padding(6)
                    ForEach(0..<5,id:\.self) { nav($0) }
                    HStack { Text(tr("Playlists","Плейлисты")).font(.headline); Spacer(); icon("plus"){ name = ""; creating = true } }.foregroundStyle(.secondary).padding(6).padding(.top,10)
                    ForEach(m.data.lists.keys.sorted(),id:\.self) { key in
                        nav(6,key).contextMenu {
                            Button(tr("Delete playlist","Удалить плейлист"),role:.destructive) {
                                m.data.lists.removeValue(forKey:key)
                                go(Place(tab:0))
                            }
                        }
                    }
                }
            }
            nav(5)
        }.padding(12).padding(.top,28).frame(width:202).background(LinearGradient(colors:[Color(white:0.085),Color(red:0.035,green:0.045,blue:0.065)],startPoint:.topLeading,endPoint:.bottomTrailing))
    }
    func group(_ s:Song)->String {
        switch page.tab { case 1:return s.artist; case 3:return s.genre; default:return s.albumID }
    }
    var songs:[Song] {
        if !search.isEmpty {
            return m.tracks.filter { [$0.title,$0.artist,$0.album,$0.genre].joined(separator:" ").localizedCaseInsensitiveContains(search) }
        }
        if page.tab == 6 {
            let map = Dictionary(uniqueKeysWithValues:m.tracks.map{($0.id,$0)})
            return (m.data.lists[page.key ?? ""] ?? []).compactMap{map[$0]}
        }
        var result = m.tracks
        if page.tab == 4 { result = result.filter{m.data.favorites.contains($0.id)} }
        if let key = page.key { result = result.filter{group($0) == key} }
        if sort == 1 { return result.sorted{$0.title.localizedStandardCompare($1.title) == .orderedAscending} }
        if sort == 2 { return result.sorted{$0.artist.localizedStandardCompare($1.artist) == .orderedAscending} }
        if page.tab == 0 && page.key != nil { return result.sorted{($0.disc,$0.number) < ($1.disc,$1.number)} }
        return result
    }
    var grouped:Bool { search.isEmpty && page.key == nil && [0,1,3].contains(page.tab) }
    func heart(_ song:Song)->some View {
        icon(m.data.favorites.contains(song.id) ? "heart.fill":"heart"){ m.favorite(song) }
    }
    @ViewBuilder func actions(_ s:Song)->some View {
        Button(tr("Play","Слушать")) { m.play(songs,s) }
        Button(tr("Toggle favorite","Избранное")) { m.favorite(s) }
        Menu(tr("Add to playlist","В плейлист")) {
            ForEach(m.data.lists.keys.sorted(),id:\.self) { key in
                Button(key) { m.data.lists[key,default:[]].append(s.id) }.disabled(m.data.lists[key]?.contains(s.id) == true)
            }
            Button(tr("New playlist…","Новый плейлист…")) { pending = s.id; name = ""; creating = true }
        }
        if page.tab == 6, let key = page.key, search.isEmpty {
            Button(tr("Remove from playlist","Убрать из плейлиста")) { m.data.lists[key]?.removeAll{$0 == s.id} }
        }
        Button(tr("Show in Finder","Показать в Finder")) { NSWorkspace.shared.activateFileViewerSelecting([s.url]) }
    }
    @State var pending:String?
    func row(_ song:Song,_ action:@escaping () -> Void)->some View {
        Button(action:action) {
            HStack(spacing:10) {
                Cover(song:song).frame(width:38,height:38)
                VStack(alignment:.leading,spacing:3) {
                    Text(song.title).fontWeight(.medium)
                    Text(song.artist).foregroundStyle(.secondary).font(.caption)
                }
                Spacer()
                if m.current?.id == song.id { Image(systemName:"waveform") }
                Text(clock(song.duration)).font(.caption).foregroundStyle(.secondary)
            }.lineLimit(1).contentShape(Rectangle())
        }
    }
    func groups(_ items:[Song])->some View {
        var seen = Set<String>()
        var covers = items.reversed().filter{seen.insert(group($0)).inserted}
        if sort != 0 { covers.sort { (page.tab == 0 ? (sort == 1 ? $0.album : $0.albumArtist) : group($0)).localizedStandardCompare(page.tab == 0 ? (sort == 1 ? $1.album : $1.albumArtist) : group($1)) == .orderedAscending } }
        return LazyVGrid(columns:[GridItem(.adaptive(minimum:list ? 350 : 137),spacing:14)],alignment:.leading,spacing:20) {
            ForEach(covers) { s in
                Button { go(Place(tab:page.tab,key:group(s))) } label: {
                    let layout = list ? AnyLayout(HStackLayout()) : AnyLayout(VStackLayout(alignment:.leading,spacing:7))
                    layout {
                        Cover(song:s).frame(width:list ? 56:nil)
                        VStack(alignment:.leading,spacing:3) {
                            Text(page.tab == 0 ? s.album : group(s)).fontWeight(.semibold).lineLimit(2)
                            if page.tab == 0 { Text(s.albumArtist).foregroundStyle(.secondary).lineLimit(1) }
                        }.frame(maxWidth:.infinity,alignment:.leading)
                    }.contentShape(Rectangle())
                }
            }
        }
    }
    var center:some View {
        let items = grouped ? m.tracks : songs
        let title = !search.isEmpty ? tr("Search","Поиск") : page.key?.components(separatedBy:"\n").first ?? labels[page.tab]
        return VStack(spacing:18) {
            HStack {
                icon("chevron.left"){ if let p = past.popLast() { future.append(page); page = p; search = "" } }.disabled(past.isEmpty)
                icon("chevron.right"){ if let p = future.popLast() { past.append(page); page = p; search = "" } }.disabled(future.isEmpty)
                Spacer()
                if m.loading { ProgressView().controlSize(.small) }
                icon("folder.badge.plus"){ m.choose() }.disabled(m.loading).help(tr("Import music","Добавить музыку"))
            }
            HStack {
                Text(page.tab == 0 && page.key != nil && search.isEmpty ? items.first?.album ?? title : title).font(.system(size:30,weight:.bold)).lineLimit(1)
                Spacer()
                if page.tab != 5 && page.tab != 6 {
                    Picker("",selection:$sort) {
                        Text(grouped ? tr("Date added","По дате добавления") : tr("Default","По умолчанию")).tag(0)
                        Text(tr("Title","Название")).tag(1)
                        Text(tr("Artist","Исполнитель")).tag(2)
                    }.labelsHidden().fixedSize()
                }
                if grouped {
                    Picker("",selection:$list) {
                        Image(systemName:"square.grid.2x2").tag(false)
                        Image(systemName:"list.bullet").tag(true)
                    }.labelsHidden().pickerStyle(.segmented).frame(width:76)
                }
            }
            if page.tab == 5 && search.isEmpty {
                HStack { Text(tr("Language","Язык")); Spacer(); Picker("",selection:$ru) { Text("English").tag(false); Text("Русский").tag(true) }.labelsHidden().frame(width:155) }
                Divider()
                Text("SONIQ 1.15 · by weer").foregroundStyle(.secondary)
                Spacer()
            } else if items.isEmpty {
                Spacer()
                if m.tracks.isEmpty {
                    Image(systemName:"waveform").font(.system(size:50)).padding()
                    Button(tr("Import music…","Добавить музыку…")) { m.choose() }.buttonStyle(.bordered).controlSize(.large).disabled(m.loading)
                    Text(tr("Select files or a folder","Выберите файлы или папку")).foregroundStyle(.secondary)
                } else { Text(tr("No tracks","Нет треков")).foregroundStyle(.secondary) }
                Spacer()
            } else {
                ScrollView {
                    if grouped { groups(items) }
                    else {
                        LazyVStack(spacing:10) {
                            ForEach(items) { s in
                                HStack { row(s){m.play(items,s)}; heart(s); Menu { actions(s) } label: { Image(systemName:"ellipsis") }.menuStyle(.borderlessButton).fixedSize() }.contextMenu { actions(s) }
                                Divider()
                            }
                        }
                    }
                }.id(page.key ?? title)
            }
        }.padding(22).frame(maxWidth:.infinity,maxHeight:.infinity).background(.black)
    }
    var right:some View {
        VStack(alignment:.leading,spacing:13) {
            Picker("",selection:$fullQueue) {
                Text(tr("Now playing","Сейчас играет")).tag(false)
                Text(tr("Queue","Очередь")).tag(true)
            }.labelsHidden().pickerStyle(.segmented)
            if !fullQueue {
                Cover(song:m.current).id(m.current?.id).transition(.opacity).animation(.easeInOut,value:m.current?.id)
                if let song = m.current {
                    HStack {
                        VStack(alignment:.leading,spacing:4) {
                            Text(song.title).font(.title3.bold()).lineLimit(1)
                            Text(song.artist).foregroundStyle(.secondary).lineLimit(1)
                        }
                        Spacer()
                        heart(song)
                    }
                    Label(song.quality,systemImage:"waveform").font(.caption).padding(6).background(.white.opacity(0.07),in:RoundedRectangle(cornerRadius:6))
                }
                Divider()
                Text(tr("Up next","Далее")).bold()
            }
            ScrollView {
                LazyVStack(spacing:10) {
                    ForEach(Array(m.queue.indices.dropFirst(fullQueue ? 0 : m.index + 1)),id:\.self) { i in
                        row(m.queue[i]) { m.start(i) }
                    }
                }
            }
        }.padding(16).padding(.top,8).frame(width:285)
    }
    var bar:some View {
        HStack {
            HStack {
                Cover(song:m.current).frame(width:62,height:62)
                VStack(alignment:.leading,spacing:4) {
                    Text(m.current?.title ?? "SONIQ").bold()
                    Text(m.current?.artist ?? "").foregroundStyle(.secondary)
                }.lineLimit(1)
                Spacer()
            }.frame(maxWidth:.infinity)
            VStack(spacing:6) {
                HStack(spacing:24) {
                    icon("shuffle"){ m.shuffle() }.opacity(m.shuffled ? 1:0.45)
                    icon("backward.end.fill"){m.step(-1)}
                    Button { m.toggle() } label: { Image(systemName:m.playing ? "pause.circle.fill":"play.circle.fill").font(.system(size:36)) }.keyboardShortcut(.space,modifiers:[])
                    icon("forward.end.fill"){m.step(1)}
                    icon("repeat"){m.looping.toggle()}.opacity(m.looping ? 1:0.45)
                }.font(.title3)
                TimelineView(.periodic(from:.now,by:0.4)) { context in
                    let now = m.player?.currentTime ?? 0
                    let end = m.player?.duration ?? 0
                    HStack {
                        Text(clock(now))
                        Slider(value:Binding(get:{now},set:{m.player?.currentTime = $0}),in:0...max(1,end)).controlSize(.small)
                        Text(clock(end))
                    }.font(.caption.monospacedDigit())
                }
            }.frame(minWidth:310,maxWidth:460)
            HStack {
                Spacer()
                icon(m.volume == 0 ? "speaker.slash":"speaker.wave.2"){m.volume = m.volume == 0 ? 0.5:0}
                Slider(value:$m.volume).frame(width:116).controlSize(.small)
                Routes().frame(width:26,height:26)
            }.frame(maxWidth:.infinity)
        }.padding(.horizontal,18).frame(height:98)
    }
    var body:some View {
        VStack(spacing:0) {
            HStack(spacing:0) { sidebar; center; Divider(); right }
            Divider()
            bar
        }.foregroundStyle(.white).buttonStyle(.plain).tint(.white).background(Color(white:0.035)).ignoresSafeArea()
        .alert(tr("New playlist","Новый плейлист"),isPresented:$creating) {
            TextField(tr("Name","Название"),text:$name)
            Button(tr("Cancel","Отмена"),role:.cancel){pending = nil}
            Button(tr("Create","Создать")){
                m.data.lists[name] = pending.map{[$0]} ?? []
                pending = nil
                go(Place(tab:6,key:name))
            }.disabled(name.trimmingCharacters(in:.whitespacesAndNewlines).isEmpty || m.data.lists[name] != nil)
        }
        .alert("SONIQ",isPresented:Binding(get:{!m.error.isEmpty},set:{_ in m.error = ""})){ Button("OK"){m.error = ""} } message:{Text(m.error)}
    }
}
