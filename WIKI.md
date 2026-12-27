# WIKI SoraCoin v1.0.0 (SoraMC)

Tài liệu vận hành đầy đủ cho plugin **SoraCoin v1.0.0** trên máy chủ SoraMC (`Leaf/Paper 26.2`, `Java 25`, múi giờ chuẩn `Asia/Ho_Chi_Minh` — `UTC+7`), thay thế hoàn toàn **PlayerPoints** và chạy song song với **SoraNap v1.4.3**.

## 1. Hệ thống lệnh (`/coin` hoặc `/soracoin`)

Lưu ý: Không dùng alias `/sc` để tránh xung đột với các plugin chat/staff khác.

### Dành cho Người chơi
- `/coin` — Mở GUI Ví Sora Coin (6 mục đối xứng, không dùng kính nền: Ví tiền, Lịch sử nạp, Lịch sử tiêu, Bảng Top, Gói nạp mới, Gói ưu đãi & Thẻ nạp). Tương thích click đơn cho cả Java và Bedrock (Geyser/Floodgate).
- `/coin me` — Xem nhanh số dư, tổng đã nạp và tổng đã tiêu.
- `/coin pay <tên> <số>` — Chuyển Sora Coin cho người chơi khác (có hỗ trợ thuế chuyển khoản trong `config.yml`).
- `/coin top [coin|nap]` — Mở Bảng Top Coin đang giữ (`coin`) hoặc Top Đại Gia Nạp (`nap`).
- `/coin history [nap|tieu]` — Mở Lịch Sử Nạp (`nap`) hoặc Lịch Sử Tiêu (`tieu`).

### Dành cho Staff chỉ đọc (`soracoin.staff`)
- `/coin look <tên>` — Xem số dư, tổng nạp và tổng tiêu của người chơi khác.
- `/coin admin log <tên> [nap|tieu]` — Tra cứu 10 giao dịch gần nhất của người chơi.

### Dành cho Admin / Console (`soracoin.admin.*`)
- `/coin manage [tên]` — Mở **GUI Quản Lý Người Chơi** (không ghi tên sẽ hiện danh sách online kèm đánh dấu ai đang có **Ưu Đãi Riêng**; click vào người chơi hoặc ghi thẳng tên sẽ thấy gói ưu đãi riêng đang mở + các gói nạp để bấm xác nhận cấp ngay, hoặc bấm **Thả Thính Ngẫu Nhiên**).
- `/coin givepack <tên> <pack_id|offer>` — Cấp gói nạp (`goi_tan_thu`, `the_tuan`, `the_premium`) hoặc chốt luôn **Ưu Đãi Riêng** đang mở (`offer`), đồng thời phát thông báo toàn server và kích hoạt danh sách lệnh SoraNap trong `package-grant.on-package-grant-commands`.
- `/coin admin offer <tên> [offer_id]` — Chủ động thả 1 gói **Thính Ưu Đãi Riêng** (12–24h) vào khung chat của người chơi.
- `/coin give <tên> <số> [--deposit] [--reason "..."]` — Cộng Sora Coin. Dùng `--deposit` để cộng vào tổng **Top Đại Gia Nạp**. Hỗ trợ biến thời gian `{date}`, `{time}`, `{datetime}` theo `UTC+7`.
- `/coin giveall <số> [--deposit] [--reason "..."]` — Cộng Sora Coin cho toàn bộ người chơi đang online.
- `/coin take <tên> <số> [--spend] [--reason "..."]` — Trừ Sora Coin (mặc định `ADMIN_TAKE`, thêm `--spend` khi gọi từ shop/NPC để ghi loại `SPEND`).
- `/coin set <tên> <số>` / `/coin reset <tên>` — Đặt số dư cụ thể hoặc đặt lại về `0`.
- `/coin broadcast <tên>` — Phát thông báo số dư của người chơi ra toàn server.
- `/coin admin migrate playerpoints [--as-deposit]` — Chuyển toàn bộ số dư từ `plugins/PlayerPoints/playerpoints.db` sang SoraCoin.
- `/coin admin reload` — Tải lại `config.yml`, `messages.yml`, `packages.yml`.
- `/coin version` — Kiểm tra phiên bản plugin đang chạy.

## 2. Gói Nạp, Thẻ Đăng Nhập Ngày & Thính Ưu Đãi Riêng

### Bảng giá Gói Nạp Mới (`packages.yml` → `topup-packages`)
Khi người chơi bấm vào bất kỳ gói nào trong mục **Gói Nạp Mới**, plugin chỉ hiển thị giá và nhắc người chơi tạo **Ticket trên Discord Server SoraMC** để Admin duyệt:
- **Gói Tân Thủ (`goi_tan_thu`)**: `25.000đ` → nhận ngay **30 Sora Coin**.
- **Gói Thẻ Tuần (`the_tuan`)**: `50.000đ` → tổng **100 Sora Coin** chia **7 ngày đăng nhập** (`Ngày 1: +16 SC` ngay khi kích hoạt, `Ngày 2–7: +14 SC/ngày` tự động cộng khi người chơi vào game theo mốc `00:00 UTC+7`, không mất ngày nếu nghỉ 1 hôm).
- **Gói Thẻ Premium (`the_premium`)**: `250.000đ` → tổng **350 Sora Coin** chia **5 ngày đăng nhập** (`+70 SC/ngày`).

### Thính Ưu Đãi Riêng (`packages.yml` → `flash-offers`, kiểu Thính FF)
- Hệ thống tự động kiểm tra định kỳ (`flash-offers.check-interval-minutes: 30`) và thả ngẫu nhiên 1 ưu đãi nạp lẻ cho từng người chơi online (thời hạn ngẫu nhiên **12–24 giờ**, cooldown mặc định `48 giờ`).
- Các mẫu mặc định: **5k → 12 SC**, **10k → 15 SC**, **10k → 20 SC**, **20k → 35 SC**.
- Người chơi nhận thông báo riêng ở chat + âm thanh, xem đếm ngược trong `/coin` → **Gói Ưu Đãi & Thẻ Nạp**, tạo ticket gửi Admin.
- Admin mở `/coin manage <tên>` sẽ thấy ngay người chơi đó đang có gói thính nào và bấm 1 click (có màn hình xác nhận) để cấp luôn — chống cấp trùng nguyên tử trong SQLite.

## 3. Chuyển đổi dữ liệu từ PlayerPoints sang SoraCoin

Lệnh migrate đọc file `plugins/PlayerPoints/playerpoints.db` ở chế độ chỉ-đọc và lưu dấu vết vào bảng `sc_migrations`, đảm bảo **không cộng trùng** nếu chạy lại.

1. **Sao lưu** file `plugins/PlayerPoints/playerpoints.db`.
2. **Thay plugin:** Tắt server, chép `SoraCoin-1.0.0.jar` vào `plugins/`, xóa `PlayerPoints.jar` nhưng **giữ lại thư mục `plugins/PlayerPoints/`**. Khởi động lại server.
3. **Chạy lệnh chuyển số dư** từ Console:
   - Chỉ chuyển số dư (Top Nạp tính mới):
     ```text
     coin admin migrate playerpoints
     ```
   - Chuyển số dư **và** cộng luôn vào Top Đại Gia Nạp:
     ```text
     coin admin migrate playerpoints --as-deposit
     ```
4. **Kiểm tra** mẫu bằng `coin look <tên>`, sau đó lưu trữ rồi xóa thư mục `plugins/PlayerPoints/`.

## 4. Tích hợp với SoraNap, Shop & PlaceholderAPI

### Kết nối SoraNap (`v1.4.3`)
- Khi người chơi nạp tự động qua **SoraNap**, đổi lệnh cộng điểm cũ `p give %player% %coin%` trong config của SoraNap thành:

```text
coin give %player% %coin% --deposit --reason "Nạp ngày {date} ({time})"
```

- Khi Admin cấp gói thủ công bằng `/coin givepack` hoặc GUI `/coin manage`, plugin sẽ tự động chạy danh sách lệnh trong `package-grant.on-package-grant-commands` (hỗ trợ `%player%`, `%vnd%`, `%coin%`, `%instant_coin%`, `%pack_id%`, `%pack_name%`) để kích hoạt thông báo / mốc tích lũy SoraNap đồng thời.

### Kết nối Shop / DeluxeMenus / Crate / NPC
```text
coin take %player% <số> --spend --reason "Mua vật phẩm ngày {date} ({time})"
```

### PlaceholderAPI (`%soracoin_*%`)
- `%soracoin_balance%` / `%soracoin_balance_formatted%` / `%soracoin_balance_shorthand%`
- `%soracoin_deposited%` / `%soracoin_deposited_formatted%`
- `%soracoin_spent%` / `%soracoin_spent_formatted%`
- `%soracoin_top_<1-50>_name%` / `%soracoin_top_<1-50>_amount%` / `%soracoin_top_<1-50>_formatted%`
- `%soracoin_top_deposit_<1-50>_name%` / `%soracoin_top_deposit_<1-50>_amount%` / `%soracoin_top_deposit_<1-50>_formatted%`

## 5. Phân quyền LuckPerms & Chặn gợi ý lệnh (3 lớp)

Mọi lệnh đều được bảo vệ qua 3 lớp: ẩn khỏi cây lệnh Brigadier (`PlayerCommandSendEvent`), lọc gợi ý tab theo quyền (`TabCompleter`), và kiểm tra quyền khi thực thi lệnh/bấm GUI.

- **Người chơi mặc định:** `soracoin.use`, `soracoin.pay`, `soracoin.top`, `soracoin.history`, `soracoin.packages`.
- **Staff chỉ đọc (`soracoin.staff`):** `soracoin.look.others`, `soracoin.admin.log`.
- **Admin (`soracoin.admin.*`):** `soracoin.admin.manage`, `soracoin.admin.give`, `soracoin.admin.take`, `soracoin.admin.set`, `soracoin.admin.broadcast`, `soracoin.admin.migrate`, `soracoin.admin.reload`.
