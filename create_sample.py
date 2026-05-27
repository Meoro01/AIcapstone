from PIL import Image, ImageDraw, ImageFont
import os

def create_sample_contract():
    # 흰 배경 이미지
    img = Image.new('RGB', (800, 1000), color='white')
    draw = ImageDraw.Draw(img)

    # 계약서 내용
    lines = [
        "부동산 임대차 계약서",
        "",
        "제1조 (목적)",
        "임대인과 임차인은 아래 부동산에 관하여 임대차 계약을 체결한다.",
        "",
        "제2조 (임대차 기간)",
        "임대차 기간은 2024년 1월 1일부터 2025년 12월 31일까지로 한다.",
        "",
        "제3조 (보증금 및 차임)",
        "보증금은 금 50,000,000원으로 하며 월 차임은 500,000원으로 한다.",
        "",
        "제4조 (계약 해지)",
        "임차인은 계약기간 내 어떠한 사유로도 계약을 해지할 수 없으며",
        "위반 시 보증금 전액을 위약금으로 임대인에게 귀속한다.",
        "",
        "제5조 (원상복구)",
        "임차인은 임대인의 귀책사유로 인한 시설 파손에 대해서도",
        "원상복구 비용 전액을 부담한다.",
        "",
        "제6조 (전대 금지)",
        "임차인은 임대인의 서면 동의 없이 본 건물을",
        "전대하거나 임차권을 양도할 수 없다.",
    ]

    # 폰트 설정 (기본 폰트 사용)
    try:
        font_title = ImageFont.truetype("malgun.ttf", 28)
        font_body  = ImageFont.truetype("malgun.ttf", 20)
    except:
        font_title = ImageFont.load_default()
        font_body  = ImageFont.load_default()

    # 텍스트 그리기
    y = 60
    for line in lines:
        if "계약서" in line:
            draw.text((400, y), line, font=font_title, fill='black', anchor='mm')
        elif line.startswith("제") and "조" in line:
            draw.text((60, y), line, font=font_body, fill='black')
        else:
            draw.text((80, y), line, font=font_body, fill='black')
        y += 40

    img.save("sample_contract.jpg", quality=95)
    print("샘플 계약서 이미지 생성 완료: sample_contract.jpg")

if __name__ == "__main__":
    create_sample_contract()