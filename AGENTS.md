# Project Rules

## Quy tắc Git Commit

- **Commit sau mỗi thay đổi độc lập**: Sau khi sửa xong mỗi bug, thêm xong mỗi tính năng, hoặc hoàn thành mỗi thay đổi độc lập trong project, bắt buộc phải tạo một commit Git riêng ngay lập tức.
- **Không gộp nhiều thay đổi**: Mỗi commit chỉ chứa các thay đổi liên quan đến một bug/tính năng/công việc cụ thể; không gộp nhiều bug hoặc tính năng khác nhau vào cùng một commit.
- **Thông điệp commit rõ ràng**: Dùng tiền tố quy ước như `fix(<scope>): ...`, `feat(<scope>): ...`, `refactor(<scope>): ...`, `chore(<scope>): ...` để dễ theo dõi và revert khi cần.

## Quy tắc Giao diện Bắt buộc (Hallmark Darkroom)

Mọi màn hình, dialog, bottom sheet, hàng cài đặt, nút bấm và thành phần overlay thêm mới hoặc chỉnh sửa đều bắt buộc tuân theo hệ thống thiết kế **Hallmark Darkroom** của dự án:

- **Token màu & đồng bộ Dark/Light**:
  - Chỉ dùng token màu `@color/af_*`, `@color/vdm_on_accent` (trong XML) và hằng màu Darkroom trong `FloatingOverlayService.kt` (cho overlay).
  - Không hardcode mã hex mới trực tiếp trong layout/code, không dùng gradient, glow, chữ gradient hay icon nhiều màu (rainbow icons).
  - Khi thêm/đổi token màu, phải cập nhật đồng bộ cả hai bảng: Dark (`amber`) ở `app/src/main/res/values/colors.xml` và Light (`fibre paper`) ở `app/src/main/res/values-notnight/colors.xml`.
  - Bảng màu chuẩn:
    - Dark (`amber`): `af_bg` `#1a1816`, `af_surface` `#221f1c`, `af_drawer` `#2b2723`, `af_surface_hi` `#35302b`, `af_stroke` `#3e3934`, `af_text` `#ebe6dc`, `af_text_secondary` `#c7c0b4`, `af_text_muted` `#968e82`, `af_accent`/`af_cobalt` `#d9923b`, `vdm_on_accent` `#1a1816`, `af_ok` `#7fb87a`, `af_warn` `#d9923b`, `af_danger` `#d95c48`.
    - Light (`fibre paper`): `af_bg` `#f3efe6`, `af_surface` `#eae4d8`, `af_drawer` `#e2dbcd`, `af_surface_hi` `#d8d0c0`, `af_stroke` `#c8bfb0`, `af_text` `#1e1b18`, `af_text_secondary` `#4a443d`, `af_text_muted` `#70685e`, `af_accent`/`af_cobalt` `#b8441e`, `vdm_on_accent` `#f3efe6`, `af_ok` `#2f6f3e`, `af_warn` `#a85518`, `af_danger` `#b83227`.

- **Hình học góc vuông (`0dp`) & đường kẻ hairline (`1dp`)**:
  - Giữ `cornerRadius="0dp"` trên mọi card, nút bấm, khung, dialog, keycap và HUD; không dùng bo tròn pill (`100dp`).
  - Phân tách bằng đường viền/hairline `1dp` màu `@color/af_stroke`.
  - Không lồng card trong card (card-inside-card) và không dùng drop shadow ở chế độ tối.

- **Tiêu đề menu/dialog không viền (borderless typographic headers)**:
  - Tiêu đề dùng cỡ `16sp`, `sans-serif-medium`, căn trái, `paddingBottom="8dp"`, chỉ có một đường hairline `1dp` phía dưới (`@drawable/bg_af_arcade_header` hoặc divider `1dp`) — tuyệt đối không đóng khung tiêu đề giống các ô tùy chọn.
  - Nút đóng ở tiêu đề dùng icon `@drawable/ic_af_close` kích thước `32×32dp` không viền.

- **Phân cấp nút bấm & độ tương phản**:
  - Mỗi màn hình/dialog chỉ có tối đa **1 nút CTA chính** nền Amber đặc (`@drawable/bg_af_btn_primary` với chữ `@color/vdm_on_accent`).
  - Trạng thái đang chọn/active dùng `@drawable/bg_af_slot_active` (nền pha accent + viền `1dp` accent).
  - Nút phụ dùng `@drawable/bg_af_btn`; cặp nút tiện ích đi cùng nhau dùng dải segmented phẳng cao `36dp` ngăn bởi hairline dọc `1dp`.
  - Hành động nguy hiểm/xóa dùng `@drawable/bg_af_btn_danger` hoặc `@drawable/bg_af_arcade_row_danger` với màu `@color/af_danger`.

- **Lưới `4dp` & kích thước đồng nhất**:
  - Spacing, padding và chiều cao tuân theo lưới `4dp`: `4, 8, 12, 16, 20, 32, 36, 40, 44, 48dp`.
  - Không dùng cỡ chữ `sp` lẻ thập phân (ví dụ `13.5sp`).
  - Các nút/control đặt cùng hàng hoặc cùng nhóm phải có chiều cao đồng nhất.

- **Typography & nội dung (copy)**:
  - Dùng sentence case; không viết IN HOA toàn bộ (ALL-CAPS) và không thêm `letterSpacing` giãn chữ trên tiêu đề hoặc nút bấm.
  - Ưu tiên `sans-serif-medium` thay cho `bold` nặng.
  - Các số liệu, FPS, độ phân giải và keycap dùng `monospace` kèm `fontFeatureSettings="tnum"`.
  - Mọi chuỗi hiển thị phải đặt trong resource và bản địa hóa đầy đủ cả `app/src/main/res/values/strings.xml` (EN) và `app/src/main/res/values-vi/strings.xml` (VI).

- **Icon vector thống nhất**:
  - Chỉ dùng vector icon thống nhất `ic_af_*` kích thước `24×24dp`, nét `1.5dp` (như `ic_af_settings`, `ic_af_info`, `ic_af_close`, `ic_af_chevron_right`, `ic_af_minus`, `ic_af_plus`, `ic_af_check`, `ic_af_trash`, `ic_af_edit`).
  - Không dùng emoji hoặc ký tự Unicode thô (`⚙`, `✕`, `✎`, `›`, `⌄`, `⊕`, ...) làm icon giao diện.

- **Overlay, HUD & chuyển động (motion)**:
  - Gom các thông số HUD (như Mapping name | FPS) trong một khung `0dp` duy nhất (`AF-HUD`, click-through), ngăn cách bằng divider dọc `1dp`; thứ tự Mapping bên trái, FPS bên phải.
  - Lưới bên trong menu overlay dùng `MATCH_PARENT` để tránh tràn chiều rộng (width overflow).
  - Animation chỉ animate trên `alpha`, `translation` hoặc `scale`, dùng `PathInterpolator(0.22f, 1f, 0.36f, 1f)`.

## Quy tắc Cấu trúc Class & Tách Trách nhiệm

Mọi tính năng mới, bản sửa lỗi hoặc refactor đều phải giữ cấu trúc class gọn, tách trách nhiệm rõ ràng ngay từ đầu:

- **Một file — một trách nhiệm (Single Responsibility)**:
  - Mỗi class/object chỉ phụ trách một miền nghiệp vụ duy nhất; không gộp nhiều manager/controller không liên quan vào chung một file.
  - `Activity` và `Service` (`MainActivity`, `FloatingOverlayService`, `VDMapperServiceImpl`) chỉ làm lớp điều phối lifecycle và gắn kết thành phần — **không nhồi thêm** dialog mới, logic lưu trữ/JSON, hay thuật toán vào các file đang vượt quá 500 dòng.
  - Mỗi dialog hoặc nhóm overlay độc lập phải đặt thành file riêng trong `ui/main/` hoặc `ui/overlay/`, giao tiếp ngược lại qua `Host` interface (theo pattern của `OverlayMacroDialog` / `OverlayCrosshairDialog`).

- **Giới hạn độ dài hàm & độ sâu lồng nhau**:
  - Hàm mới không vượt quá ~60–80 dòng và tối đa 3 mức lồng (`if`/`when`/`for`/lambda). Nếu một hàm đảm nhận nhiều pha (dựng UI, xử lý sự kiện, chuyển đổi dữ liệu), phải tách thành các helper nhỏ có tên rõ nghĩa ngay lúc viết.
  - Không viết nhiều local function hoặc sub-dialog lồng bên trong một hàm lớn; tách thành method `private` hoặc class/file riêng.

- **Tách ranh giới UI / State / Storage**:
  - Không đọc/ghi `SharedPreferences`, parse JSON hay gọi lệnh shell trực tiếp bên trong hàm dựng UI; đẩy sang tầng `model/`, `graphics/`, `engine/` hoặc `service/`.
  - Model chỉ chứa dữ liệu và logic tuần tự hóa thực sự được dùng; không tạo boilerplate thừa (như `Parcelable` nếu không truyền qua IPC/Intent) và xóa ngay field/class không còn tham chiếu.

- **Tổ chức package & chống lặp code**:
  - Đặt file mới đúng package chức năng (`ui/main/`, `ui/overlay/`, `ui/widget/`, `model/`, `engine/`, `service/`, `graphics/`, `backup/`); không thêm file mới vào root package `com.dha.axisforge` (trừ entrypoint Android hoặc lớp JNI có gắn tên hàm C++).
  - Trước khi viết tiện ích dùng chung (`dp`, kiểm tra thiết bị input, escape shell, listener seekbar...), kiểm tra và tái sử dụng helper sẵn có thay vì copy-paste giữa nhiều class.

