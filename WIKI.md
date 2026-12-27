# WIKI SoraCoin v1.0.0 (SoraMC)

## 1. Hệ thống lệnh (`/coin` hoặc `/soracoin`)

### Dành cho Người chơi
- `/coin` — Mở GUI Ví Sora Coin (7 mục: Ví tiền, Lịch sử nạp, Lịch sử tiêu, Bảng Top, Gói nạp mới, Gói ưu đãi, Nhập code).
- `/coin me` — Xem nhanh số dư, tổng đã nạp và tổng đã tiêu.
- `/coin pay <tên> <số>` — Chuyển Sora Coin cho người chơi khác.
- `/coin top [coin|nap]` — Mở Bảng Top Coin đang giữ hoặc Top Đại Gia Nạp.
- `/coin history [nap|tieu]` — Mở Lịch Sử Nạp hoặc Lịch Sử Tiêu.
- `/coin code <mã>` — Nhập mã nạp 1 lượt.

### Dành cho Staff chỉ đọc (`soracoin.staff`)
- `/coin look <tên>` — Xem số dư người khác.
- `/coin admin log <tên> [nap|tieu]` — Tra cứu 10 giao dịch gần nhất của người chơi.
- `/coin code info <mã>` — Xem chi tiết trạng thái, người tạo, người nhập và HSD của mã.
- `/coin code list [chuadung|dadung|hethan|dahuy]` — Liệt kê 15 mã gần nhất.

### Dành cho Admin / Console (`soracoin.admin.*`)
- `/coin give <tên> <số> [--deposit] [--reason "..."]` — Cộng Sora Coin (hỗ trợ `{date}`, `{time}`, `{datetime}` chuẩn `UTC+7`).
- `/coin giveall <số> [--deposit] [--reason "..."]` — Cộng Sora Coin cho toàn bộ người đang online.
- `/coin take <tên> <số> [--reason "..."]` — Trừ Sora Coin (tự ghi vào Lịch Sử Tiêu).
- `/coin set <tên> <số>` / `/coin reset <tên>` — Đặt hoặc reset số dư.
- `/coin broadcast <tên>` — Phát thông báo số dư của người chơi toàn server.
- `/coin code taoma <số> [--hsd 7d|31/12/2026|none] [--target <tên>] [--bonus] [ghi chú]` — Tạo 1 mã nạp duy nhất 1 lượt (kèm nút click sao chép trong game).
- `/coin code gen <số_lượng> <số_coin> [--hsd ...] [--bonus] [ghi chú]` — Tạo lô mã (tối đa 200 mã/lần), tự lưu ra `plugins/SoraCoin/exports/`.
- `/coin code huy <mã>` — Thu hồi mã chưa sử dụng.
- `/coin admin migrate playerpoints` — Nhập số dư từ `plugins/PlayerPoints/playerpoints.db`.
- `/coin admin reload` — Tải lại `config.yml`, `messages.yml`, `packages.yml`.

## 2. Phân quyền LuckPerms & Chặn gợi ý lệnh

Mọi lệnh đều chặn 3 lớp (`PlayerCommandSendEvent` + `TabCompleter` lọc theo quyền + kiểm tra quyền khi thực thi và click GUI).

- Cấp cho nhóm `helper` (chỉ xem, không sửa tiền/tạo mã):
  `lp group helper permission set soracoin.staff true`
- Chặn 1 người/nhóm không cho dùng `/coin pay`:
  `lp group default permission set soracoin.pay false`
- Ẩn hoàn toàn lệnh `/coin` khỏi 1 nhóm:
  `lp group <tên> permission set soracoin.use false`

## 3. PlaceholderAPI (`%soracoin_*%`)
- `%soracoin_balance%` — Số dư nguyên (ví dụ `1500`)
- `%soracoin_balance_formatted%` — Số dư có dấu phẩy (`1,500`)
- `%soracoin_balance_shorthand%` — Dạng rút gọn (`1.5K`)
- `%soracoin_deposited%` / `%soracoin_deposited_formatted%` — Tổng đã nạp tích lũy
- `%soracoin_spent%` / `%soracoin_spent_formatted%` — Tổng đã tiêu
- `%soracoin_top_<1-50>_name%` / `%soracoin_top_<1-50>_amount%` / `%soracoin_top_<1-50>_formatted%` — Top Coin đang giữ
- `%soracoin_top_deposit_<1-50>_name%` / `%soracoin_top_deposit_<1-50>_amount%` / `%soracoin_top_deposit_<1-50>_formatted%` — Top Đại Gia Nạp
