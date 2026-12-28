// Android: components/ManualBook.kt (android/app/src/main/java/app/apexx/pointyclicky/)
import PDFKit
import SwiftUI
import UIKit

// MARK: - The booklet
//
// A game's manual as the booklet it came in (24 Dec 2026: "I want to turn the pages
// again, almost smell the booklet"). The second named exception to the pixel law, after GOG's
// sign-in (STYLE.md, "The manual's pages"): the pages are the manual's own scans, drawn smooth at
// the screen's resolution on a soft paper tone, turned by UIKit's own page curl under the finger,
// with a gutter shadow at the spine, a few page edges on the thicker side and a soft shadow under
// the booklet. Everything round the booklet is pixel (ManualReader). It is UIKit, so the lint has
// nothing to catch; nothing else may use what is here.

/// The paper's look: one tone, a whisper of grain, the spine's shade. Nothing else is skeuomorphic.
enum Paper {
    /// Warm, not yellow: a scan's white becomes this (multiplied), its ink stays ink.
    static let tone = UIColor(red: 0.957, green: 0.933, blue: 0.875, alpha: 1)
    /// The page edges under the top page, a shade darker each one down.
    static let edge = UIColor(red: 0.90, green: 0.87, blue: 0.80, alpha: 1)
    static let edgeLine = UIColor(red: 0.55, green: 0.50, blue: 0.42, alpha: 0.55)
    /// The gutter: the shade a page takes as it bends into the spine, as a share of its width.
    static let gutterWidth: CGFloat = 0.11
    static let gutterShade: CGFloat = 0.26
    /// The spine's side of a single page (an iPad upright): stapled, so lighter.
    static let spineShade: CGFloat = 0.14
    /// The most page edges a side shows, and each one's step out and down, in points.
    static let edges = 6
    static let edgeStep: CGFloat = 1.5
    static let edgeDrop: CGFloat = 0.9
    /// The booklet's shadow on the table: soft and wide, and a tight contact shadow under it.
    static let shadowRadius: CGFloat = 18
    static let shadowOpacity: Float = 0.6
    static let shadowDrop: CGFloat = 10
    static let contactRadius: CGFloat = 3
    static let contactOpacity: Float = 0.45
    /// Room round the booklet for its edges and shadow, in points: at least this, and on a big
    /// screen a share of its short side, so the booklet lies on the table rather than filling it.
    static let margin: CGFloat = 16
    static let marginShare: CGFloat = 0.05
    static func margin(_ room: CGSize) -> CGFloat { max(margin, (min(room.width, room.height) * marginShare).rounded()) }
    /// The grain: a tile of soft noise, multiplied, between these two greys.
    static let grainLow: CGFloat = 0.955

    /// A 128-pixel tile of paper grain, made once (seeded, so every page has the same paper).
    static let grain: UIImage = {
        let side = 128
        var bytes = [UInt8](repeating: 255, count: side * side)
        var seed: UInt32 = 0x5EED
        func next() -> CGFloat { seed = seed &* 1_664_525 &+ 1_013_904_223; return CGFloat(seed >> 8) / CGFloat(1 << 24) }
        // Fibres: short, faint horizontal runs over fine noise.
        for i in 0..<bytes.count { bytes[i] = UInt8(255 * (1 - (1 - grainLow) * next() * 0.6)) }
        for _ in 0..<220 {
            let y = Int(next() * CGFloat(side)), x0 = Int(next() * CGFloat(side)), len = 3 + Int(next() * 9)
            let v = UInt8(255 * (1 - (1 - grainLow) * (0.7 + 0.3 * next())))
            for k in 0..<len { bytes[y * side + (x0 + k) % side] = min(bytes[y * side + (x0 + k) % side], v) }
        }
        let provider = CGDataProvider(data: Data(bytes) as CFData)!
        let cg = CGImage(width: side, height: side, bitsPerComponent: 8, bitsPerPixel: 8, bytesPerRow: side,
                         space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGBitmapInfo(rawValue: 0),
                         provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)!
        return UIImage(cgImage: cg)
    }()
}

/// A manual's pages, rendered from the PDF at the size they're shown, on paper, cached by their
/// bytes (`cacheBytes`; the Pages sheet's thumbnails in a small cache of their own, so they never
/// push the booklet's pages out), and rendered ahead of the turn (so the curl never lifts a blank
/// page). One document, one lock.
final class ManualPages: @unchecked Sendable {
    let count: Int
    /// The first page's width for its height: every page is laid out at it.
    let aspect: CGFloat
    private let doc: PDFDocument
    private let lock = NSLock()
    private let cache = NSCache<NSString, UIImage>()
    private let thumbs = NSCache<NSString, UIImage>()
    /// The pages' cache, in bytes: a sixty-fourth of the device's memory (128 MB with 8 GB), from 48 to 160 MB.
    static let cacheBytes = Int(min(max(ProcessInfo.processInfo.physicalMemory / 64, 48 << 20), 160 << 20))
    static let thumbBytes = 8 << 20
    /// A page this small (pixels wide) is a thumbnail.
    static let thumbWidth: CGFloat = 400
    private let queue = DispatchQueue(label: "app.apexx.pointyclicky.manual", qos: .userInitiated)

    /// Nil for a PDF the reader can't lay out (no pages, or a first page with no size): the reader
    /// says it can't open it (ManualWords.wontOpen).
    init?(url: URL) {
        guard let doc = PDFDocument(url: url), doc.pageCount > 0, let first = doc.page(at: 0) else { return nil }
        let b = first.bounds(for: .mediaBox)
        let aspect = first.rotation % 180 == 0 ? b.width / b.height : b.height / b.width
        guard aspect.isFinite, aspect > 0 else { return nil }
        self.doc = doc
        self.aspect = aspect
        count = doc.pageCount
        cache.totalCostLimit = Self.cacheBytes
        thumbs.totalCostLimit = Self.thumbBytes
    }

    private func key(_ i: Int, _ pixels: CGSize) -> NSString { "\(i)@\(Int(pixels.width))" as NSString }
    private func store(_ pixels: CGSize) -> NSCache<NSString, UIImage> { pixels.width <= Self.thumbWidth ? thumbs : cache }

    func cached(_ i: Int, pixels: CGSize) -> UIImage? { store(pixels).object(forKey: key(i, pixels)) }

    /// Page `i` (from 0) at `pixels`: from the cache, or rendered now (its cost its bytes: 4 a pixel).
    func image(_ i: Int, pixels: CGSize) -> UIImage {
        lock.lock(); defer { lock.unlock() }
        let k = key(i, pixels), c = store(pixels)
        if let hit = c.object(forKey: k) { return hit }
        let out = render(i, pixels: pixels)
        c.setObject(out, forKey: k, cost: Int(pixels.width * pixels.height) * 4)
        return out
    }

    /// Page `i` at `pixels` off the main thread, handed back on it.
    func load(_ i: Int, pixels: CGSize, done: @escaping @MainActor (UIImage) -> Void) {
        queue.async { [self] in
            let img = image(i, pixels: pixels)
            DispatchQueue.main.async { MainActor.assumeIsolated { done(img) } }
        }
    }

    /// The pages about to be needed, rendered in the background.
    func prefetch(_ indices: [Int], pixels: CGSize) {
        for i in indices where i >= 0 && i < count && cached(i, pixels: pixels) == nil {
            queue.async { [self] in _ = image(i, pixels: pixels) }
        }
    }

    /// The scan on white, then laid on the paper (multiplied: the white takes the paper's tone and
    /// grain, the ink stays), so a transparent scan and a white one look the same.
    private func render(_ i: Int, pixels: CGSize) -> UIImage {
        let rect = CGRect(origin: .zero, size: pixels)
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        fmt.opaque = true
        let renderer = UIGraphicsImageRenderer(size: pixels, format: fmt)
        let scan = renderer.image { ctx in
            UIColor.white.setFill(); ctx.fill(rect)
            guard let page = doc.page(at: i) else { return }
            let cg = ctx.cgContext
            cg.interpolationQuality = .high
            let b = page.bounds(for: .mediaBox)
            let turned = page.rotation % 180 != 0
            cg.translateBy(x: 0, y: pixels.height)
            cg.scaleBy(x: 1, y: -1)
            // Page space to the image, rotation included.
            cg.scaleBy(x: pixels.width / (turned ? b.height : b.width), y: pixels.height / (turned ? b.width : b.height))
            cg.concatenate(page.transform(for: .mediaBox))
            page.draw(with: .mediaBox, to: cg)
        }
        return renderer.image { ctx in
            Paper.tone.setFill(); ctx.fill(rect)
            let cg = ctx.cgContext
            cg.setBlendMode(.multiply)
            UIColor(patternImage: Paper.grain).setFill()
            cg.fill(rect)
            scan.draw(in: rect, blendMode: .multiply, alpha: 1)
        }
    }
}

/// One page of the booklet (or the nothing beside the cover, `index` nil): the page on its paper,
/// shaded where it bends into the spine.
final class ManualPageController: UIViewController {
    enum Side { case left, right, single }
    let slot: Int
    let index: Int?
    let side: Side
    private let pages: ManualPages
    let picture = UIImageView()
    private let gutter = CAGradientLayer()
    private var shown: CGSize = .zero

    init(slot: Int, index: Int?, side: Side, pages: ManualPages) {
        self.slot = slot; self.index = index; self.side = side; self.pages = pages
        super.init(nibName: nil, bundle: nil)
    }
    required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        guard index != nil else { view.backgroundColor = .clear; view.isOpaque = false; return }
        view.backgroundColor = Paper.tone
        picture.frame = view.bounds
        picture.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        picture.contentMode = .scaleToFill
        view.addSubview(picture)
        let shade = side == .single ? Paper.spineShade : Paper.gutterShade
        gutter.colors = [UIColor.black.withAlphaComponent(0).cgColor, UIColor.black.withAlphaComponent(shade * 0.35).cgColor,
                         UIColor.black.withAlphaComponent(shade).cgColor]
        gutter.locations = [0, 0.7, 1]
        // Toward the spine: the left page's right edge, the right page's (and a single page's) left.
        gutter.startPoint = CGPoint(x: side == .left ? 0 : 1, y: 0.5)
        gutter.endPoint = CGPoint(x: side == .left ? 1 : 0, y: 0.5)
        view.layer.addSublayer(gutter)
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        guard let index, view.bounds.width > 0 else { return }
        let w = view.bounds.width * Paper.gutterWidth * (side == .single ? 0.6 : 1)
        CATransaction.begin(); CATransaction.setDisableActions(true)
        gutter.frame = CGRect(x: side == .left ? view.bounds.width - w : 0, y: 0, width: w, height: view.bounds.height)
        CATransaction.commit()
        guard view.bounds.size != shown else { return }
        shown = view.bounds.size
        let scale = view.window?.screen.scale ?? traitCollection.displayScale
        let pixels = CGSize(width: (shown.width * scale).rounded(), height: (shown.height * scale).rounded())
        // At once: the curl lifts a snapshot of this view as the turn starts, so the page must be
        // on it (rendered ahead, it is nearly always in the cache already).
        picture.image = pages.image(index, pixels: pixels)
    }
}

/// The page edges under the top page, on the thicker side of each half (more on the right at
/// the start, more on the left by the end), and nothing where there's no page.
final class ManualEdgesView: UIView {
    struct Stack: Equatable { var rect: CGRect; var count: Int; var leftward: Bool }
    var stacks: [Stack] = [] { didSet { if stacks != oldValue { setNeedsDisplay() } } }

    override init(frame: CGRect) { super.init(frame: frame); isOpaque = false; backgroundColor = .clear; contentMode = .redraw }
    required init?(coder: NSCoder) { fatalError() }

    override func draw(_ r: CGRect) {
        guard let cg = UIGraphicsGetCurrentContext() else { return }
        for s in stacks where s.count > 0 {
            for i in stride(from: s.count, through: 1, by: -1) {
                let d = CGFloat(i)
                let leaf = s.rect.offsetBy(dx: (s.leftward ? -1 : 1) * d * Paper.edgeStep, dy: d * Paper.edgeDrop)
                let shade = 1 - 0.025 * d
                var rr: CGFloat = 0, gg: CGFloat = 0, bb: CGFloat = 0, aa: CGFloat = 0
                Paper.edge.getRed(&rr, green: &gg, blue: &bb, alpha: &aa)
                cg.setFillColor(red: rr * shade, green: gg * shade, blue: bb * shade, alpha: 1)
                cg.fill(leaf)
                cg.setStrokeColor(Paper.edgeLine.cgColor)
                cg.setLineWidth(0.5)
                cg.stroke(leaf.insetBy(dx: 0.25, dy: 0.25))
            }
        }
    }
}

/// The booklet: UIKit's page curl over the manual's pages, laid out as a stapled booklet
/// (two pages and the spine in the middle in landscape, the cover alone on the right first; one
/// page and the spine at the left upright), its edges and shadow behind it, and a pinch into a page.
final class BookletController: UIViewController, UIPageViewControllerDataSource, UIPageViewControllerDelegate,
                               UIGestureRecognizerDelegate, UIScrollViewDelegate {
    let pages: ManualPages
    /// The pages showing (from 0), after every turn and jump.
    var onPage: (ClosedRange<Int>) -> Void = { _ in }
    /// A page is open in the zoom (true) or back in the booklet.
    var onZoom: (Bool) -> Void = { _ in }

    private var pvc: UIPageViewController?
    private(set) var spread = true
    /// The first slot showing: the left one in a spread (even), the page upright.
    private var slot = 0
    private var turning = false
    /// A finger's turn is in flight (UIKit's curl, from willTransitionTo to didFinishAnimating): the
    /// arrows and the contents wait for it to land.
    private var fingerTurning = false
    private let table = UIView()          // the booklet's shadows
    private let wide = CALayer(), contact = CALayer()
    private let edges = ManualEdgesView()
    private var book = CGRect.zero         // the whole booklet, open (both halves in a spread)
    private let feel = UIImpactFeedbackGenerator(style: .light)

    init(pages: ManualPages, start: Int = 0) {
        self.pages = pages
        super.init(nibName: nil, bundle: nil)
        slot = start
    }
    required init?(coder: NSCoder) { fatalError() }

    // MARK: Slots
    //
    // A spread's slots are a booklet's sides: 0 the nothing left of the cover, 1 the cover (page 0),
    // then page s-1 on slot s, made even with a nothing after the back cover where it needs one.
    // Upright, a slot is a page.

    private var slots: Int { spread ? (pages.count + 2) / 2 * 2 : pages.count }
    private func index(_ s: Int) -> Int? {
        let i = spread ? s - 1 : s
        return i >= 0 && i < pages.count ? i : nil
    }
    private func slot(for index: Int) -> Int { spread ? (index + 1) / 2 * 2 : index }
    private var showing: ClosedRange<Int> {
        let ids = (spread ? [slot, slot + 1] : [slot]).compactMap(index)
        return (ids.first ?? 0)...(ids.last ?? 0)
    }

    private func controller(_ s: Int) -> ManualPageController {
        ManualPageController(slot: s, index: index(s), side: spread ? (s % 2 == 0 ? .left : .right) : .single, pages: pages)
    }
    private func controllers(at s: Int) -> [UIViewController] { spread ? [controller(s), controller(s + 1)] : [controller(s)] }

    // MARK: Layout

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        for l in [wide, contact] {
            l.shadowColor = UIColor.black.cgColor
            table.layer.addSublayer(l)
        }
        wide.shadowRadius = Paper.shadowRadius; wide.shadowOpacity = Paper.shadowOpacity; wide.shadowOffset = CGSize(width: 0, height: Paper.shadowDrop)
        contact.shadowRadius = Paper.contactRadius; contact.shadowOpacity = Paper.contactOpacity; contact.shadowOffset = CGSize(width: 0, height: 1)
        table.isUserInteractionEnabled = false
        edges.isUserInteractionEnabled = false
        view.addSubview(table)
        view.addSubview(edges)
        let pinch = UIPinchGestureRecognizer(target: self, action: #selector(pinched))
        pinch.delegate = self
        view.addGestureRecognizer(pinch)
        // A double tap brings the page in close at the tapped spot (and a double tap there goes back).
        doubleTap.addTarget(self, action: #selector(doubleTappedBook))
        doubleTap.numberOfTapsRequired = 2
        doubleTap.delegate = self
        view.addGestureRecognizer(doubleTap)
        feel.prepare()
    }
    private let doubleTap = UITapGestureRecognizer()

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let b = view.bounds
        guard b.width > 0, b.height > 0 else { return }
        let nowSpread = b.width > b.height
        let first = showing.lowerBound
        let m = Paper.margin(b.size)
        let room = b.insetBy(dx: m + CGFloat(Paper.edges) * Paper.edgeStep, dy: m)
        let across: CGFloat = nowSpread ? 2 : 1
        var h = min(room.height, room.width / (across * pages.aspect))
        h = h.rounded(.down)
        let w = (h * pages.aspect).rounded(.down)
        // A little high of centre, so the shadow below has room and the booklet sits on the table.
        let newBook = CGRect(x: ((b.width - w * across) / 2).rounded(), y: ((b.height - h) / 2 - Paper.shadowDrop / 3).rounded(),
                             width: w * across, height: h)
        guard newBook != book || nowSpread != spread || pvc == nil else { return }
        // The room changed (an iPad turned): a page open close, or being pinched, goes back at once.
        dropZoom()
        let rebuild = nowSpread != spread || pvc == nil
        spread = nowSpread
        book = newBook
        table.frame = b
        edges.frame = b
        if rebuild {
            slot = slot(for: pvc == nil ? slot : first)
            build()
        } else {
            pvc?.view.frame = book
        }
        decorate()
        prefetch()
    }

    private func build() {
        if let old = pvc { old.willMove(toParent: nil); old.view.removeFromSuperview(); old.removeFromParent() }
        let spine: UIPageViewController.SpineLocation = spread ? .mid : .min
        let p = UIPageViewController(transitionStyle: .pageCurl, navigationOrientation: .horizontal,
                                     options: [.spineLocation: NSNumber(value: spine.rawValue)])
        p.isDoubleSided = spread
        p.dataSource = self
        p.delegate = self
        p.view.backgroundColor = .clear
        addChild(p)
        view.insertSubview(p.view, aboveSubview: edges)
        p.view.frame = book
        p.didMove(toParent: self)
        p.setViewControllers(controllers(at: slot), direction: .forward, animated: false)
        // An edge tap waits to be sure it isn't the first of a double tap (the zoom's).
        for g in p.gestureRecognizers where g is UITapGestureRecognizer { g.require(toFail: doubleTap) }
        pvc = p
        onPage(showing)
    }

    /// The shadow under what's open (the cover alone: its half), and the page edges beneath.
    private func decorate() {
        let half = CGRect(x: book.minX, y: book.minY, width: spread ? book.width / 2 : book.width, height: book.height)
        let leftHere = spread && index(slot) != nil
        let rightHere = index(spread ? slot + 1 : slot) != nil
        var open = CGRect.null
        if leftHere { open = open.union(half) }
        if rightHere { open = open.union(spread ? half.offsetBy(dx: half.width, dy: 0) : half) }
        if open.isNull { return }
        // Leaves under each side, as a share of the booklet's, up to Paper.edges.
        func count(_ under: Int, of total: Int) -> Int {
            under <= 0 ? 0 : max(1, Int((Double(under) / Double(max(1, total)) * Double(Paper.edges)).rounded(.up)))
        }
        let leaves = spread ? slots / 2 : pages.count
        let underLeft = spread ? slot / 2 - 1 : 0
        let underRight = spread ? (slots - slot) / 2 - 1 : pages.count - 1 - slot
        var stacks: [ManualEdgesView.Stack] = []
        if leftHere { stacks.append(.init(rect: half, count: count(underLeft, of: leaves - 1), leftward: true)) }
        if rightHere {
            stacks.append(.init(rect: spread ? half.offsetBy(dx: half.width, dy: 0) : half,
                                count: count(underRight, of: leaves - 1), leftward: false))
        }
        // The shadow takes in the edges too.
        var under = open
        for s in stacks where s.count > 0 {
            let d = CGFloat(s.count)
            under = under.union(s.rect.offsetBy(dx: (s.leftward ? -1 : 1) * d * Paper.edgeStep, dy: d * Paper.edgeDrop))
        }
        CATransaction.begin()
        CATransaction.setAnimationDuration(0.25)
        for l in [wide, contact] {
            l.frame = table.bounds
            l.shadowPath = UIBezierPath(rect: under).cgPath
        }
        CATransaction.commit()
        UIView.transition(with: edges, duration: 0.2, options: [.transitionCrossDissolve, .allowUserInteraction]) {
            self.edges.stacks = stacks
        }
    }

    private var pagePixels: CGSize {
        let scale = view.window?.screen.scale ?? traitCollection.displayScale
        let w = spread ? book.width / 2 : book.width
        return CGSize(width: (w * scale).rounded(), height: (book.height * scale).rounded())
    }

    /// The next two spreads each way, rendered ahead.
    private func prefetch() {
        let s = showing
        pages.prefetch(Array((s.lowerBound - 4)...(s.upperBound + 4)), pixels: pagePixels)
    }

    // MARK: Turning

    func pageViewController(_ p: UIPageViewController, viewControllerBefore vc: UIViewController) -> UIViewController? {
        guard let page = vc as? ManualPageController, page.slot > 0 else { return nil }
        return controller(page.slot - 1)
    }

    func pageViewController(_ p: UIPageViewController, viewControllerAfter vc: UIViewController) -> UIViewController? {
        guard let page = vc as? ManualPageController, page.slot + 1 < slots else { return nil }
        return controller(page.slot + 1)
    }

    func pageViewController(_ p: UIPageViewController, willTransitionTo pending: [UIViewController]) {
        fingerTurning = true
        Sfx.play(.page)
        feel.prepare()
    }

    func pageViewController(_ p: UIPageViewController, didFinishAnimating finished: Bool,
                            previousViewControllers: [UIViewController], transitionCompleted completed: Bool) {
        if finished { fingerTurning = false }
        guard completed, let first = p.viewControllers?.first as? ManualPageController else { return }
        slot = first.slot
        feel.impactOccurred(intensity: 0.55)
        onPage(showing)
        decorate()
        prefetch()
    }

    /// A turn by the chrome's arrows: a spread (or a page) on or back.
    func turn(_ by: Int) { go(to: slot + by * (spread ? 2 : 1)) }

    /// To the spread with page `index` in it (the contents).
    func open(_ index: Int) { go(to: slot(for: index)) }

    private func go(to s: Int) {
        guard let pvc, !turning, !fingerTurning, s != slot, s >= 0, s < slots else { return }
        turning = true
        Sfx.play(.page)
        let forward = s > slot
        slot = s
        pvc.setViewControllers(controllers(at: s), direction: forward ? .forward : .reverse, animated: true) { [weak self] _ in
            guard let self else { return }
            turning = false
            feel.impactOccurred(intensity: 0.55)
            onPage(showing)          // once the page has landed, as a finger's turn says it
            decorate()
        }
        prefetch()
    }

    // MARK: The zoom (pinch into a page; pinch out, a tap off it, or the ✕ puts it back)

    private var lift: (page: ManualPageController, from: CGRect, at: CGPoint)?
    private var snap: UIImageView?
    private let dim = UIView()
    private var scroll: UIScrollView?
    private var zoomPicture: UIImageView?
    private var zoomFrom = CGRect.zero
    private var pinchedUnder = false
    private static let zoomMax: CGFloat = 4
    private static let zoomOpen: CGFloat = 1.12
    private static let zoomPixels: CGFloat = 2400

    func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool { scroll == nil && !turning }
    /// The pinch and the double tap go with the curl's own gestures, never wait on them.
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { g === doubleTap }

    @objc private func pinched(_ g: UIPinchGestureRecognizer) {
        switch g.state {
        case .began:
            guard let pvc, let page = pageUnder(g.location(in: pvc.view)) else { return }
            // The curl lets go: a pinch is never a turn.
            pvc.gestureRecognizers.forEach { $0.isEnabled = false; $0.isEnabled = true }
            let from = page.view.convert(page.view.bounds, to: view)
            let s = UIImageView(image: page.picture.image)
            s.frame = from
            s.backgroundColor = Paper.tone
            dim.frame = view.bounds
            dim.backgroundColor = UIColor(Theme.app.ink)
            dim.alpha = 0
            view.addSubview(dim)
            view.addSubview(s)
            snap = s
            lift = (page, from, g.location(in: view))
        case .changed:
            guard let lift, let snap else { return }
            let k = max(0.7, g.scale)
            let p = g.location(in: view)
            snap.frame = CGRect(x: lift.at.x + (lift.from.minX - lift.at.x) * k + (p.x - lift.at.x),
                                y: lift.at.y + (lift.from.minY - lift.at.y) * k + (p.y - lift.at.y),
                                width: lift.from.width * k, height: lift.from.height * k)
            dim.alpha = min(1, max(0, (k - 1) * 1.6)) * 0.9
        default:
            guard let lift, let snap else { return }
            if g.scale < Self.zoomOpen || g.state == .cancelled {
                UIView.animate(withDuration: 0.22, delay: 0, options: .curveEaseOut) {
                    snap.frame = lift.from; self.dim.alpha = 0
                } completion: { _ in snap.removeFromSuperview(); self.dim.removeFromSuperview() }
            } else {
                openZoom(lift.page, showing: snap.frame, from: lift.from)
                snap.removeFromSuperview()
            }
            self.lift = nil
            self.snap = nil
        }
    }

    private func pageUnder(_ p: CGPoint) -> ManualPageController? {
        let shown = (pvc?.viewControllers ?? []).compactMap { $0 as? ManualPageController }.filter { $0.index != nil }
        guard !shown.isEmpty else { return nil }
        if shown.count == 1 || !spread { return shown[0] }
        return p.x < (pvc?.view.bounds.midX ?? 0) ? shown[0] : shown[1]
    }

    /// The page fitted to the reader, with room round it.
    private var zoomFit: CGRect {
        let room = view.bounds.insetBy(dx: Paper.margin, dy: Paper.margin)
        let h = min(room.height, room.width / pages.aspect)
        let w = h * pages.aspect
        return CGRect(x: (view.bounds.width - w) / 2, y: (view.bounds.height - h) / 2, width: w, height: h)
    }

    private func openZoom(_ page: ManualPageController, showing now: CGRect, from: CGRect) {
        guard let index = page.index else { return }
        let fit = zoomFit
        let sv = UIScrollView(frame: view.bounds)
        sv.delegate = self
        sv.minimumZoomScale = 1
        sv.maximumZoomScale = Self.zoomMax
        sv.bouncesZoom = true
        sv.showsHorizontalScrollIndicator = false
        sv.showsVerticalScrollIndicator = false
        sv.contentInsetAdjustmentBehavior = .never
        sv.backgroundColor = .clear
        let pic = UIImageView(image: page.picture.image)
        pic.backgroundColor = Paper.tone
        pic.frame = CGRect(origin: .zero, size: fit.size)
        pic.layer.shadowColor = UIColor.black.cgColor
        pic.layer.shadowOpacity = Paper.shadowOpacity
        pic.layer.shadowRadius = Paper.shadowRadius
        pic.layer.shadowOffset = CGSize(width: 0, height: Paper.shadowDrop)
        sv.addSubview(pic)
        sv.contentSize = fit.size
        view.addSubview(sv)
        scroll = sv
        zoomPicture = pic
        zoomFrom = from
        // No turn while a page is open close: the curl and the edge taps wait until it's back.
        pvc?.gestureRecognizers.forEach { $0.isEnabled = false }
        // Where the fingers left it: as big, in the same place.
        let k = min(Self.zoomMax, max(1, now.width / fit.width))
        sv.zoomScale = k
        center(sv)
        sv.contentOffset = CGPoint(x: -now.minX, y: -now.minY)
        settle(sv)
        let side = max(fit.width, fit.height) * Self.zoomMax * (view.window?.screen.scale ?? 2)
        let cap = min(1, Self.zoomPixels / side)
        let pixels = CGSize(width: (fit.width * Self.zoomMax * (view.window?.screen.scale ?? 2) * cap).rounded(),
                            height: (fit.height * Self.zoomMax * (view.window?.screen.scale ?? 2) * cap).rounded())
        pages.load(index, pixels: pixels) { [weak pic] img in pic?.image = img }
        let double = UITapGestureRecognizer(target: self, action: #selector(doubleTapped))
        double.numberOfTapsRequired = 2
        sv.addGestureRecognizer(double)
        let single = UITapGestureRecognizer(target: self, action: #selector(tappedOff))
        single.require(toFail: double)
        sv.addGestureRecognizer(single)
        onZoom(true)
    }

    /// A double tap on the booklet: that page opened in the zoom and brought in close where it was tapped.
    @objc private func doubleTappedBook(_ g: UITapGestureRecognizer) {
        guard let pvc, let page = pageUnder(g.location(in: pvc.view)) else { return }
        zoomIn(page, at: g.location(in: page.view))
    }

    /// `page` opened in the zoom from where it lies, then brought in to `Self.zoomTap` round `point`
    /// (in the page's own coordinates).
    private func zoomIn(_ page: ManualPageController, at point: CGPoint) {
        guard scroll == nil, !turning else { return }
        let from = page.view.convert(page.view.bounds, to: view)
        dim.frame = view.bounds
        dim.backgroundColor = UIColor(Theme.app.ink)
        dim.alpha = 0
        view.addSubview(dim)
        openZoom(page, showing: from, from: from)
        UIView.animate(withDuration: 0.25) { self.dim.alpha = 0.9 }
        guard let sv = scroll, let pic = zoomPicture else { return }
        let p = CGPoint(x: point.x / max(1, from.width) * pic.bounds.width, y: point.y / max(1, from.height) * pic.bounds.height)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) { [weak self] in self?.zoom(sv, to: p, in: pic) }
    }

    private static let zoomTap: CGFloat = 2.5
    private func zoom(_ sv: UIScrollView, to p: CGPoint, in pic: UIView) {
        let size = CGSize(width: sv.bounds.width / Self.zoomTap, height: sv.bounds.height / Self.zoomTap)
        sv.zoom(to: CGRect(x: p.x - size.width / 2, y: p.y - size.height / 2, width: size.width, height: size.height), animated: true)
    }

    #if DEBUG
    /// The right-hand page opened in the zoom and brought in close, as a double tap would (`-manual-tour`).
    func showZoom() {
        guard let page = (pvc?.viewControllers ?? []).compactMap({ $0 as? ManualPageController }).last(where: { $0.index != nil }) else { return }
        zoomIn(page, at: CGPoint(x: page.view.bounds.width * 0.3, y: page.view.bounds.height * 0.3))
    }
    #endif

    /// Back into bounds after the hand-over (the fingers may have left it past an edge).
    private func settle(_ sv: UIScrollView) {
        let maxX = max(0, sv.contentSize.width - sv.bounds.width), maxY = max(0, sv.contentSize.height - sv.bounds.height)
        let want = CGPoint(x: min(max(sv.contentOffset.x, -sv.contentInset.left), maxX + sv.contentInset.right),
                           y: min(max(sv.contentOffset.y, -sv.contentInset.top), maxY + sv.contentInset.bottom))
        if want != sv.contentOffset { UIView.animate(withDuration: 0.25) { sv.contentOffset = want } }
    }

    /// A page smaller than the screen sits in its middle.
    private func center(_ sv: UIScrollView) {
        let x = max(0, (sv.bounds.width - sv.contentSize.width) / 2), y = max(0, (sv.bounds.height - sv.contentSize.height) / 2)
        sv.contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x)
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { zoomPicture }

    func scrollViewDidZoom(_ sv: UIScrollView) {
        center(sv)
        if sv.isZooming && sv.zoomScale < 0.85 { pinchedUnder = true }
        dim.alpha = min(0.9, max(0, sv.zoomScale - 0.55) * 2)
    }

    func scrollViewDidEndZooming(_ sv: UIScrollView, with view: UIView?, atScale scale: CGFloat) {
        if pinchedUnder { pinchedUnder = false; closeZoom() }
    }

    @objc private func doubleTapped(_ g: UITapGestureRecognizer) {
        guard let sv = scroll, let pic = zoomPicture else { return }
        if sv.zoomScale > 1.01 { sv.setZoomScale(1, animated: true); return }
        zoom(sv, to: g.location(in: pic), in: pic)
    }

    /// A tap on the dim round the page closes it, as the ✕ does.
    @objc private func tappedOff(_ g: UITapGestureRecognizer) {
        guard let pic = zoomPicture, !pic.bounds.contains(g.location(in: pic)) else { return }
        closeZoom()
    }

    /// The zoom and a pinch in flight, gone at once with nothing animated (the booklet's being laid out again).
    private func dropZoom() {
        if lift != nil || snap != nil { snap?.removeFromSuperview(); snap = nil; lift = nil }
        guard scroll != nil || dim.superview != nil else { return }
        scroll?.removeFromSuperview()
        scroll = nil
        zoomPicture = nil
        dim.removeFromSuperview()
        pvc?.gestureRecognizers.forEach { $0.isEnabled = true }
        onZoom(false)
    }

    /// The page back into the booklet, where it came from.
    func closeZoom() {
        guard let sv = scroll, let pic = zoomPicture else { return }
        let now = pic.convert(pic.bounds, to: view)
        let back = UIImageView(image: pic.image)
        back.contentMode = .scaleToFill
        back.frame = now
        view.addSubview(back)
        sv.removeFromSuperview()
        scroll = nil
        zoomPicture = nil
        pvc?.gestureRecognizers.forEach { $0.isEnabled = true }
        onZoom(false)
        UIView.animate(withDuration: 0.25, delay: 0, options: .curveEaseOut) {
            back.frame = self.zoomFrom
            self.dim.alpha = 0
        } completion: { _ in back.removeFromSuperview(); self.dim.removeFromSuperview() }
    }
}

/// The chrome's way to the booklet (its arrows, the contents, the ✕ over a zoomed page).
@MainActor final class ManualLink {
    weak var booklet: BookletController?
}

/// The booklet in SwiftUI.
struct ManualBook: UIViewControllerRepresentable {
    let pages: ManualPages
    let link: ManualLink
    let onPage: (ClosedRange<Int>) -> Void
    let onZoom: (Bool) -> Void
    /// The page to open at (the one last read).
    var start = 0

    func makeUIViewController(context: Context) -> BookletController {
        let c = BookletController(pages: pages, start: min(max(start, 0), pages.count - 1))
        c.onPage = onPage
        c.onZoom = onZoom
        link.booklet = c
        return c
    }

    func updateUIViewController(_ c: BookletController, context: Context) {}
}
