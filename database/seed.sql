-- CollabSystem Demo Seed Data (MySQL 8.0, idempotent)
-- Demo password for all seeded accounts: DemoPass123!
-- BCrypt hashes generated via org.mindrot:jbcrypt:0.4 with work factor 12.

USE collab_db;

INSERT INTO users (id, username, password_hash, display_name, role)
VALUES
    (1, 'teacher1', '$2a$12$91TweRn1vYXhIvy5tlctKuLmP9oDe2f14KmpYICjrHoxC37Xad04W', 'Prof. Minh', 'TEACHER'),
    (2, 'alice',    '$2a$12$S0Ju010r/FtoRmj/5KIipONTKclc0TRJoJ7X0OxTR6ggY0XWdDA9C', 'Alice Nguyen', 'MEMBER'),
    (3, 'bob',      '$2a$12$ffhTSn/SHRAqg2f7KwPXUuqNGYsVAKXO.VmZN8YRg6vUSOP34TXFe', 'Bob Tran', 'MEMBER')
ON DUPLICATE KEY UPDATE
    display_name = VALUES(display_name),
    role = VALUES(role);

INSERT INTO rooms (id, name, description, multicast_ip, multicast_port, created_by)
VALUES
    (1, 'General Lobby',       'Sanh chung trao doi thong bao va ho tro ky thuat', '230.0.0.1', 5501, 1),
    (2, 'Network Engineering', 'Phong thao luan TCP, UDP, Multicast, P2P va RMI',   '230.0.0.2', 5502, 1),
    (3, 'Project Lab',         'Nhom thuc hanh truyen file P2P & goi thoai UDP',    '230.0.0.3', 5503, 2)
ON DUPLICATE KEY UPDATE
    description = VALUES(description),
    multicast_ip = VALUES(multicast_ip),
    multicast_port = VALUES(multicast_port);

INSERT IGNORE INTO room_members (room_id, user_id)
VALUES
    (1, 1), (1, 2), (1, 3),
    (2, 1), (2, 2), (2, 3),
    (3, 1), (3, 2), (3, 3);

INSERT INTO messages (id, room_id, sender_id, message_type, content)
VALUES
    (1, 1, 1, 'TEXT', 'Chao mung cac ban den voi lop hoc phan tan CollabSystem!'),
    (2, 1, 2, 'TEXT', 'Em chao thay, em da ket noi phong hoc thanh cong.'),
    (3, 2, 1, 'TEXT', 'Chu de hom nay: TCP Framing, Hybrid P2P File Transfer va Java RMI.'),
    (4, 2, 3, 'TEXT', 'Em chuan bi san moi truong demo 2 may trong mang LAN.')
ON DUPLICATE KEY UPDATE
    content = VALUES(content);

INSERT INTO quizzes (id, room_id, title, description, duration_sec, created_by, is_active)
VALUES
    (1, 1, 'Kiem tra Giao thuc Tang Giao van', 'TCP, UDP, Multicast va dieu khien luong', 180, 1, 1),
    (2, 2, 'Kiem tra Kien truc Phan tan & Bao mat', 'Java RMI, Hybrid P2P, SSRF va BCrypt', 240, 1, 1)
ON DUPLICATE KEY UPDATE
    title = VALUES(title),
    description = VALUES(description),
    duration_sec = VALUES(duration_sec),
    is_active = VALUES(is_active);

INSERT INTO quiz_questions (id, quiz_id, question_order, prompt, options_json, correct_index, points)
VALUES
    (1,  1, 1, 'Trong TCP, co che nao giup tach dung ranh gioi tung goi tin thay vi bi gop luong (stream)?',
         '["Length-prefix framing (4-byte do dai + payload)", "Chi goi flush() sau moi lan ghi", "Dung port ngau nhien", "Tat Nagle khong can framing"]', 0, 10),
    (2,  1, 2, 'Dai dia chi IPv4 nao duoc IANA quy dinh cho UDP Multicast (lop D)?',
         '["192.168.0.0 - 192.168.255.255", "224.0.0.0 - 239.255.255.255", "172.16.0.0 - 172.31.255.255", "10.0.0.0 - 10.255.255.255"]', 1, 10),
    (3,  1, 3, 'Jitter buffer trong goi thoai UDP co tac dung chinh gi?',
         '["Ma hoa du lieu giong noi bang AES", "Sap xep lai goi den tre/lech thu tu va lam muot phat lai", "Tang kich thuoc MTU cua card mang", "Thay the hoan toan TCP handshake"]', 1, 10),
    (4,  1, 4, 'Vi sao chia se man hinh UDP phai chia frame anh thanh nhieu fragment nho (~1200 byte)?',
         '["De tranh phan manh IP va mat ca frame khi vuot MTU 1500 byte", "Vi UDP khong cho phep gui hon 512 byte", "Vi JPEG chi nen duoc tung block 1200 byte", "De giam so luong thread server"]', 0, 10),
    (5,  1, 5, 'Khi mat 1 fragment trong 1 frame UDP, chien luoc an toan cho video/man hinh la gi?',
         '["Dung toan bo cuoc goi cho den khi truyen lai", "Bo frame bi hong va cho frame moi ke tiep", "Tu dong sinh byte 0 thay the", "Chuyen sang gui qua Java RMI"]', 1, 10),

    (6,  2, 1, 'Trong mo hinh P2P lai (Hybrid P2P) cua he thong, vai tro cua Server trung tam la gi?',
         '["Luu tru toan bo file nguoi dung tai len", "Dieu phoi dang nhap, phong va cap IP/Port cho cac peer", "Chuyen tiep 100% goi am thanh UDP", "Thay the database MySQL"]', 1, 10),
    (7,  2, 2, 'Bien phap nao chong tan cong SSRF hieu qua khi server fetch URL xem truoc lien ket?',
         '["Chi kiem tra chuoi URL khong chua tu localhost", "Phan giai DNS truoc, chan loopback/private/link-local va tat auto-redirect", "Dung HTTP GET khong gioi han kich thuoc", "Tin tuong header Host tu client gui len"]', 1, 10),
    (8,  2, 3, 'Tai sao truyen file P2P dung SHA-256 checksum o nguoi gui va nguoi nhan?',
         '["De nen kich thuoc tep xuong 50%", "De xac minh tinh toan ven du lieu tep sau khi nhan xong", "De tang bang thong TCP", "De thay the xac thuc token"]', 1, 10),
    (9,  2, 4, 'ObjectInputFilter trong Java RMI (JDK 17+) dung de lam gi?',
         '["Tang toc do tuan tu hoa JSON", "Gioi han danh sach lop duoc phep giai tuan tu (chong gadget RCE)", "Ma hoa mat khau nguoi dung", "Mo cong firewall Windows"]', 1, 10),
    (10, 2, 5, 'Cong cu nao dam bao an toan khi luu mat khau trong MySQL?',
         '["MD5 khong salt", "SHA-1 co dinh", "BCrypt voi cost factor >= 10 va salt ngau nhien moi user", "Base64 encode"]', 2, 10)
ON DUPLICATE KEY UPDATE
    prompt = VALUES(prompt),
    options_json = VALUES(options_json),
    correct_index = VALUES(correct_index),
    points = VALUES(points);
