// The farm list. It lives in Firestore (document content/farms), not in the site's own files, so farms can be
// added, changed or switched off without publishing a new version of the site. The last copy that loaded is
// kept in this browser and shown while a fresher one is fetched, or when there is no connection.
const SDK = "https://www.gstatic.com/firebasejs/13.4.0/";
const KEPT = "ahs.farmFeed";

/// What the document holds: the farm list and the drop table as JSON text, and an on/off switch for each farm.
/// Returns the farms that are switched on (a farm with no switch is on) and their drop tables.
export function resolveFeed(feed) {
  const active = feed.active || {};
  const farms = (JSON.parse(feed.farms).farms || []).filter((farm) => active[farm.id] !== false);
  const drops = feed.drops ? JSON.parse(feed.drops) : null;
  if (drops?.farms) drops.farms = Object.fromEntries(farms.filter((f) => drops.farms[f.id]).map((f) => [f.id, drops.farms[f.id]]));
  return { farms, drops, version: feed.version ?? null };
}

/// The copy kept from the last visit, or null.
export function keptFarms() {
  try { return resolveFeed(JSON.parse(localStorage.getItem(KEPT))); } catch { return null; }
}

/// The current list from Firestore. Throws when it can't be reached or read.
export async function fetchFarms() {
  const [{ initializeApp, getApps, getApp }, { getFirestore, doc, getDoc }, config] = await Promise.all([
    import(`${SDK}firebase-app.js`), import(`${SDK}firebase-firestore-lite.js`),
    fetch("firebase-config.json").then((r) => { if (!r.ok) throw new Error("No Firebase settings"); return r.json(); }),
  ]);
  // The AI features may have started Firebase already; there is one app either way.
  const app = getApps().length ? getApp() : initializeApp(config);
  const found = await getDoc(doc(getFirestore(app), "content", "farms"));
  if (!found.exists()) throw new Error("No farm list has been published");
  const { farms, drops, active, version } = found.data();
  const feed = { farms, drops, active, version };
  const resolved = resolveFeed(feed);   // throws on a list that can't be read, before it replaces the kept copy
  try { localStorage.setItem(KEPT, JSON.stringify(feed)); } catch { /* private window or full storage: just not kept */ }
  return resolved;
}
