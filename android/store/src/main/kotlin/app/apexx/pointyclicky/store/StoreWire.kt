// No iOS twin: the words the app and the store's process say to each other (build.gradle.kts).
package app.apexx.pointyclicky.store

/** The one thing the app shares with the store's process: names and numbers. Nothing here
 *  touches Google's code, so the app may load it. Everything that crosses is a Messenger message
 *  whose data is a plain Bundle (strings, booleans, numbers, lists of Bundles): no object, no
 *  memory and no native code is shared. Each request carries its number in `arg1` and the app's
 *  Messenger in `replyTo`; the answer comes back with the same `what` and `arg1`.
 *
 *  The rules about products (which id is PointyClicky+, how a pass's id is made, what counts as
 *  held) stay in the app (Plus.kt): the store only asks Google Play and says what it answered. */
object StoreWire {
    /** The components, by name: the app never loads their classes. */
    const val SERVICE = "app.apexx.pointyclicky.store.StoreService"
    const val ACTIVITY = "app.apexx.pointyclicky.store.StoreActivity"

    // MARK: Requests to the service (and what each answer holds)

    /** What Google Play holds. Answer: CONNECTED; SUBS and INAPP, each a list of purchases
     *  (absent if that question failed). Every purchase it reads is acknowledged. */
    const val READ = 1
    /** One product: ID, SUBS (a subscription, else a one-time product). Answer: FOUND, PRICE
     *  (as Google Play words it for this country; absent if it has none). */
    const val PRODUCT = 2
    /** A Play Integrity token: CLOUD (the Cloud project's number), HASH (the request hash, hex).
     *  Answer: TOKEN (absent if none could be had). */
    const val INTEGRITY = 3
    /** Sent by the store, unasked: a purchase arrived while the app is open (ask READ again). */
    const val CHANGED = 4
    /** The purchase screen's answer: BOUGHT. */
    const val BUY = 5

    // MARK: The purchase screen's extras (ACTIVITY)

    /** "buy" (ID, SUBS, REPLY, REQUEST) or "review". */
    const val OP = "op"
    const val OP_BUY = "buy"
    const val OP_REVIEW = "review"
    /** The app's Messenger, for the answer. */
    const val REPLY = "reply"
    const val REQUEST = "request"

    // MARK: Keys

    const val ID = "id"
    const val SUBS = "subs"
    const val INAPP = "inapp"
    const val CONNECTED = "connected"
    const val FOUND = "found"
    const val PRICE = "price"
    const val CLOUD = "cloud"
    const val HASH = "hash"
    const val TOKEN = "token"
    const val BOUGHT = "bought"
    /** A purchase: PRODUCTS (its product ids), PURCHASED (Play says purchased, not pending),
     *  TOKEN, TIME (when, ms). */
    const val PRODUCTS = "products"
    const val PURCHASED = "purchased"
    const val TIME = "time"

    // MARK: How a purchase ended (BOUGHT)

    const val YES = 0
    const val CANCELLED = 1
    const val PENDING = 2
    const val FAILED = 3
}
