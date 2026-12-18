# Báo cáo kiểm thử PoC Offline Translator

## 1. Dung lượng model thực tế trên đĩa

- `model-packages/stt/sherpa-onnx-whisper-base`: **432.1 MB**
- `model-packages/translation/m2m100-418m-int8`: **476.5 MB**
- `model-packages/translation/nllb-200-600m-int8`: **617.4 MB**
- `model-packages/tts/mms-khm`: **108.8 MB**
- `model-packages/tts/vits-piper-en_US-lessac-medium`: **77.4 MB**
- `model-packages/tts/vits-piper-vi_VN-vais1000-medium`: **77.4 MB**
- `model-packages/tts/vits-piper-zh_CN-huayan-medium`: **77.4 MB**
- **Tổng cộng `model-packages/`**: **1866.9 MB**

## 2. So sánh dịch thuật: VI → EN / ZH / KM

### Chiều VI → EN

| Câu gốc (VI) | NLLB-200 (CC-BY-NC) | M2M100 (MIT) |
| :--- | :--- | :--- |
| Xin chào! Rất vui được gặp bạn. | It's nice to meet you. *(236ms)* | Hello! I am glad to see you. *(194ms)* |
| Vui lòng kiểm tra lại thông tin đăng ký của khách. | Please check the guest registration information again. *(252ms)* | Please check the guest registration information. *(209ms)* |
| Bạn có thể cho tôi biết đường đến nhà máy không? | Can you tell me the way to the factory? *(291ms)* | Can you tell me the way to the factory? *(209ms)* |
| Vui lòng đội mũ bảo hộ trước khi vào khu vực sản xuất. | Please wear a helmet before entering the production area. *(346ms)* | Please wear a protective hat before entering the production area. *(225ms)* |

### Chiều VI → ZH

| Câu gốc (VI) | NLLB-200 (CC-BY-NC) | M2M100 (MIT) |
| :--- | :--- | :--- |
| Xin chào! Rất vui được gặp bạn. | 您好,很高兴见到您. *(301ms)* | 你好!很高兴见到你。 *(192ms)* |
| Vui lòng kiểm tra lại thông tin đăng ký của khách. | 请检查客人的登记信息. *(300ms)* | 请重新查看客人登记信息。 *(182ms)* |
| Bạn có thể cho tôi biết đường đến nhà máy không? | 你能告诉我去工厂的路吗? *(299ms)* | 你能告诉我到工厂的路吗? *(204ms)* |
| Vui lòng đội mũ bảo hộ trước khi vào khu vực sản xuất. | 在进入生产区之前,请戴安全帽. *(327ms)* | 请在进入生产区之前戴上防护帽子。 *(238ms)* |

### Chiều VI → KM

| Câu gốc (VI) | NLLB-200 (CC-BY-NC) | M2M100 (MIT) |
| :--- | :--- | :--- |
| Xin chào! Rất vui được gặp bạn. | អរគុណ! រីករាយណាស់ ដែលបានស្គាល់អ្នក។ *(299ms)* | សូមអស្ចារ្យ! សូមអស្ចារ្យដើម្បីរកឃើញអ្នក។ *(293ms)* |
| Vui lòng kiểm tra lại thông tin đăng ký của khách. | សូម ពិនិត្យ ព័ត៌មាន លិខិត ចុះ ឈ្មោះ របស់ ភ្ញៀវ។ *(439ms)* | សូមស្វែងរកទិន្នន័យអតិថិជនរបស់អ្នក។ *(285ms)* |
| Bạn có thể cho tôi biết đường đến nhà máy không? | តើ អ្នក អាច ប្រាប់ ខ្ញុំ ផ្លូវ ទៅ កាន់ រោងចក្រ បាន ទេ? *(433ms)* | តើអ្នកអាចផ្តល់ឱ្យខ្ញុំដំណើរទៅរោងចក្រទេ? *(263ms)* |
| Vui lòng đội mũ bảo hộ trước khi vào khu vực sản xuất. | សូម ពាក់ ក្បាល សុវត្ថិភាព មុន ពេល ចូល ទីតាំង ផលិតកម្ម។ *(485ms)* | សូមទាញយកកញ្ចប់ការពារមុនពេលចូលទៅក្នុងតំបន់ផលិត។ *(326ms)* |

## 3. So sánh dịch ngược: EN / ZH / KM → VI

| Chiều | Câu gốc | NLLB-200 (CC-BY-NC) | M2M100 (MIT) |
| :--- | :--- | :--- | :--- |
| EN → VI | Please check the visitor registration information again. | Vui lòng kiểm tra lại thông tin đăng ký du khách. *(342ms)* | Vui lòng kiểm tra lại thông tin đăng ký khách truy cập. *(232ms)* |
| ZH → VI | 请再次确认访客登记信息。 | Xin một lần nữa xác nhận thông tin đăng ký của khách. *(359ms)* | Vui lòng xác nhận lại thông tin đăng ký khách truy cập. *(245ms)* |
| KM → VI | សូមពិនិត្យមើលព័ត៌មានចុះឈ្មោះភ្ញៀវម្តងទៀត។ | Vui lòng xem lại thông tin đăng ký khách. *(297ms)* | Xem thêm thông tin đăng ký *(152ms)* |

## 4. Kiểm thử TTS → STT (Vòng tròn âm thanh Offline)

| Ngôn ngữ | Văn bản đầu vào (TTS) | File WAV | Thời gian TTS | Kết quả STT (Whisper Base) |
| :--- | :--- | :--- | :--- | :--- |
| VI | Vui lòng kiểm tra lại thông tin đăng ký của khách. | `sample_vi.wav` (2.2s) | 61 ms | Vô lòng kiểm tra lại thông tin đăng *(320ms)* |
| EN | Please check the guest registration information again. | `sample_en.wav` (2.8s) | 75 ms | Please check the guest registration information again. *(245ms)* |
| ZH | 请检查客人的登记信息. | `sample_zh.wav` (2.4s) | 64 ms | 清查客人的登記信息 *(284ms)* |
| KM | សូម ពិនិត្យ ព័ត៌មាន លិខិត ចុះ ឈ្មោះ របស់ ភ្ញៀវ។ | `sample_km.wav` (3.1s) | 394 ms | sombiliat poan amin de kat joch mo baku *(296ms)* |