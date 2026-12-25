# Moosa Khata — Auto Sync

User sirf shop code lagata hai, baqi sab auto hai. Koi GitHub, token ya
setup nahi hai.

## Kaise kaam karta hai
1. Code se workspace hash + AES-256 key banti hai (PBKDF2, 120k rounds).
2. App khulte hi, har entry/change ke baad, aur internet wapis aane par
   app free public MQTT brokers (HiveMQ, EMQX, Mosquitto — TLS 8883) se
   judta hai.
3. Har event alag retained, QoS 1, AES-256-GCM band message hai:
   `moosa-khata/v1/<workspace-hash>/e/<eventId>`. Topic mein code kabhi
   nahi aata. PUBACK aaye tabhi entry "synced" hoti hai.
4. Bill picture encrypted chunks mein jati hai
   (`att/<sha>/<part>` + `attmeta/<sha>` marker).
5. Merge ID se hota hai: dono phone ek sath entry karen to dono rehti
   hain, duplicate nahi banta, correction void event se sync hoti hai,
   supplier fields par aakhri tabdeeli jeet-ti hai.
6. Naya phone code lagate hi retained data le leta hai aur sync-request
   bhi bhejta hai; online phone poora hisaab dobara bhej deta hai.
7. Create par registry check hota hai: code pehle se ho to
   "This code is already in use. Join it, or make another code."
   Join par account na mile to saaf message. Internet na ho to account
   khul jata hai aur sync internet aate hi khud shuru ho jata hai.
8. Settings mein sach wala status: Synced / N to send / No internet,
   last sync time. Sync now button sirf foran cycle ke liye hai.

## Sachai / limits
- Code hi chabi hai: jise code pata hai woh hisaab khol sakta hai.
  Code sirf apne logo ko do, alag sa code rakho.
- Free broker retained data gira sakta hai (2026-12-25 live test: EMQX
  public par retained wapis nahi mila, live delivery theek thi). Isi
  liye self-healing re-publish + sync-request hai, aur encrypted backup
  file asal backup hai.
- Code unique server check nahi hota; create wala registry check galti
  se do dukaan ek code lene se rokta hai.
