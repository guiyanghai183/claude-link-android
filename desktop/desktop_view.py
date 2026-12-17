"""Desktop pairing view. All measurements are in logical pixels at 96 DPI."""
import ctypes
import sys
import tkinter as tk
from tkinter import ttk

import qrcode
from PIL import Image, ImageDraw, ImageTk

BG, WHITE, TEXT, SUB = "#f3f5f9", "#ffffff", "#17191e", "#616875"
BLUE, PALE, LINE, RED = "#006ce0", "#e9f3ff", "#e6e9ef", "#c73231"


def prepare_screen():
    if sys.platform == "win32":
        ctypes.windll.user32.SetProcessDPIAware()


def artwork(width, height, draw):
    # Render small round controls and line drawings at 4x for smooth edges.
    image = Image.new("RGBA", (width*4,height*4))
    draw(ImageDraw.Draw(image))
    return image.resize((width,height), Image.Resampling.LANCZOS)


def picture(width, height, draw):
    return ImageTk.PhotoImage(artwork(width,height,draw))


def app_icon(size):
    def draw(d):
        k = size*4/200
        def rect(coords,r,fill):
            d.rounded_rectangle(tuple(round(x*k) for x in coords),round(k*r),fill=fill)
        rect((0,0,199,199),48,"#007aff")
        rect((32,48,162,137),15,WHITE)
        rect((43,59,151,126),6,"#007aff")
        rect((73,146,111,155),4,WHITE)
        rect((114,83,176,170),14,"#007aff")
        rect((122,91,169,162),9,WHITE)
        rect((135,151,156,156),3,"#007aff")
    return artwork(size,size,draw)


class DesktopView:
    def __init__(self, root, addresses):
        self.root = root
        root.title("Claude Link  ·  桌面对话")
        root.configure(bg=BG)
        root.resizable(False,False)
        self.scale = min(root.winfo_fpixels("1i")/96,
                         (root.winfo_screenheight()-108)/584,
                         (root.winfo_screenwidth()-24)/832)
        px = self.px
        root.geometry(f"{px(832)}x{px(584)}")
        self.art = {}
        self.switches = []
        self.choices = {"chatgpt":tk.BooleanVar(value=True), "codex":tk.BooleanVar(value=True)}
        self.allow_chat = tk.BooleanVar(value=False)
        self.mode = None
        self.icon = ImageTk.PhotoImage(app_icon(px(48)))
        root.iconphoto(True,self.icon)
        self.place(tk.Label(root,image=self.icon,bg=BG,bd=0),28,24,48,48)
        self.label(root,"Claude Link",90,20,245,34,25,True,bg=BG)
        self.label(root,"桌面对话",91,54,230,21,14,color=SUB,bg=BG)
        self.badge = self.place(tk.Label(root,bd=0,bg=BG,compound="center",
                                         font=self.font(13,True)),672,31,132,34)
        self.left = self.card(28,94,358,460)
        self.graphic = self.place(tk.Label(self.left,bd=0,bg=WHITE),29,14,300,300)
        self.heading = self.label(self.left,"",14,277,330,34,21,True,center=True)
        self.status = self.label(self.left,"",11,315,336,58,14,color=SUB,center=True)
        self.status.configure(wraplength=px(332))
        self.button = self.action(self.left,"开启配对",26,388,306,48,primary=True)
        network = self.card(406,94,398,158)
        self.label(network,"连接地址",22,16,134,28,18,True)
        self.label(network,"局域网 / VPN",264,18,112,25,13,color=SUB,anchor="e")
        self.label(network,"电脑 IPv4 地址",22,58,200,22,13,color=SUB)
        self.label(network,"端口",274,58,100,22,13,color=SUB)
        style = ttk.Style(root)
        style.theme_use("clam")
        style.layout("Toggle.TCheckbutton",[("Checkbutton.label", {"sticky":"nswe"})])
        style.configure("Toggle.TCheckbutton",background=WHITE)
        style.map("Toggle.TCheckbutton",background=[("active",WHITE),("disabled",WHITE)])
        style.configure("Link.TCombobox",padding=px(7),arrowsize=px(16),arrowcolor=SUB,
                        fieldbackground="#f3f5f8",background="#f3f5f8",bordercolor=LINE,lightcolor=LINE,darkcolor=LINE)
        style.map("Link.TCombobox",fieldbackground=[("disabled","#f3f5f8")],
                  foreground=[("disabled",SUB)],bordercolor=[("focus",BLUE)])
        self.host = self.place(ttk.Combobox(network,values=addresses,font=self.font(16),
                                            style="Link.TCombobox"),22,86,238,44)
        if addresses:
            self.host.current(0)
        self.port = self.place(tk.Entry(network,font=self.font(16),bd=0,justify="center",
                                        bg="#f3f5f8",disabledbackground="#f3f5f8",
                                        disabledforeground=SUB,highlightbackground=LINE,
                                        highlightcolor=BLUE,highlightthickness=1),274,86,102,44)

        share = self.card(406,270,398,240)
        self.label(share,"共享内容",22,13,126,29,18,True)
        self.export_button = self.action(share,"导入 ChatGPT 正文",194,13,186,30)
        for i,(title,note,value) in enumerate([
                ("ChatGPT","标题、时间与原对话链接",self.choices["chatgpt"]),
                ("Codex","标题、时间与可用的对话正文",self.choices["codex"]),
                ("允许手机续聊","使用电脑账号在 Codex 原会话中发送",self.allow_chat)]):
            y = 50+i*60
            self.place(tk.Frame(share,bg=LINE),22,y,354,1)
            self.label(share,title,22,y+7,288,23,15,True)
            self.label(share,note,22,y+31,291,21,13,color=SUB)
            self.switch(share,y+14,value,title)
        self.hint = self.label(root,"",409,521,290,32,13,color=SUB,bg=BG)
        self.revoke_button = self.action(root,"解除配对",701,519,103,36,danger=True)

    def px(self,n):
        return max(1,round(self.scale*n)) if n else 0

    def font(self,size,bold=False):
        return ("Microsoft YaHei UI",-self.px(size),"bold" if bold else "normal")

    def place(self,widget,x,y,w,h):
        inset = getattr(widget.master,"inset",0)
        widget.place(x=self.px(x)-inset,y=self.px(y)-inset,width=self.px(w),height=self.px(h))
        return widget

    def label(self,parent,text,x,y,w,h,size,bold=False,color=TEXT,bg=WHITE,center=False,anchor="w"):
        return self.place(tk.Label(parent,text=text,font=self.font(size,bold),fg=color,bg=bg,
                                   bd=0,padx=0,pady=0,anchor="center" if center else anchor),x,y,w,h)

    def rounded(self,w,h,r,color):
        key = (w,h,r,color)
        if key not in self.art:
            width,height = self.px(w),self.px(h)
            self.art[key] = picture(width,height,lambda d:d.rounded_rectangle(
                (0,0,width*4-1,height*4-1),self.px(r)*4,fill=color))
        return self.art[key]

    def card(self,x,y,w,h):
        box = tk.Label(self.root,image=self.rounded(w,h,22,WHITE),bd=0,bg=BG)
        self.place(box,x,y,w,h)
        panel = self.place(tk.Frame(self.root,bg=WHITE),x+8,y+8,w-16,h-16)
        panel.inset = self.px(8)
        return panel

    def action(self,parent,title,x,y,w,h,primary=False,danger=False):
        bg = BG if danger else WHITE
        normal = BLUE if primary else bg
        hover = "#005fc8" if primary else ("#fce3e4" if danger else PALE)
        control = tk.Button(parent,text=title,compound="center",bd=0,relief="flat",
                            bg=bg,activebackground=bg,fg=WHITE if primary else RED if danger else BLUE,
                            activeforeground=WHITE if primary else RED if danger else BLUE,
                            disabledforeground="#959da9",padx=0,pady=0,highlightthickness=0,
                            font=self.font(16 if primary else 13,primary),cursor="hand2")
        control.configure(image=self.rounded(w,h,13,normal))
        def paint(color):
            if control["state"] == "normal":
                control.configure(image=self.rounded(w,h,13,color))
        control.bind("<Enter>",lambda e:paint(hover) if control["state"]=="normal" else None)
        control.bind("<Leave>",lambda e:paint(normal))
        control.bind("<FocusIn>",lambda e:paint(hover))
        control.bind("<FocusOut>",lambda e:paint(normal))
        return self.place(control,x,y,w,h)

    def switch(self,parent,y,value,title):
        button = ttk.Checkbutton(parent,variable=value,text=title,style="Toggle.TCheckbutton",
                                 cursor="hand2",takefocus=True,compound="image")
        fixed = tk.Label(parent,bg=WHITE,bd=0)
        def paint(*_):
            disabled = button.instate(["disabled"])
            color = (("#80b8f4" if disabled else "#007aff") if value.get()
                     else ("#e4e6eb" if disabled else "#c5c9d1"))
            def draw(d):
                k = self.scale*4
                def box(*coords):
                    return tuple(round(c*k) for c in coords)
                if button.focus_get() == button:
                    d.rounded_rectangle(box(0,0,55,33),16*k,outline=BLUE,width=4)
                d.rounded_rectangle(box(4,3,51,30),14*k,fill=color)
                left = 26 if value.get() else 6
                d.ellipse(box(left,5,left+23,28),fill=WHITE)
            button.art = picture(self.px(56),self.px(34),draw)
            button.configure(image=button.art)
            if disabled:
                button.place_forget()
                fixed.configure(image=button.art)
                self.place(fixed,322,y,56,34)
            else:
                fixed.place_forget()
                self.place(button,322,y,56,34)
        value.trace_add("write",paint)
        button.bind("<FocusIn>",paint)
        button.bind("<FocusOut>",paint)
        self.switches.append((button,paint))
        paint()

    def lock(self,active):
        state = "disabled" if active else "normal"
        for item in [self.host,self.port,self.export_button]:
            item.configure(state=state)
        for item,paint in self.switches:
            item.configure(state=state)
            paint()
        self.export_button.configure(image="" if active else self.rounded(186,30,13,WHITE))
        self.hint.configure(text="修改设置前，请先暂停共享。" if active else "请选择手机能访问的电脑地址。")

    def illustration(self,kind,size):
        def draw(d):
            k = self.px(size)*4/200
            def points(*coords):
                return tuple(round(x*k) for x in coords)
            def rect(coords,r,fill):
                d.rounded_rectangle(points(*coords),round(k*r),fill=fill)
            def stroke(coords,color,width):
                d.line(points(*coords),fill=color,width=round(k*width),joint="curve")
            active = kind == "paired"
            d.ellipse(points(2,2,198,198),fill="#e8f8f1" if active else "#edf5ff")
            d.ellipse(points(24,24,176,176),fill="#d4f2e4" if active else "#ddecff")
            tint = "#139964" if active else "#007aff"
            rect((37,56,151,134),10,tint)
            rect((42,61,146,124),6,WHITE)
            rect((87,131,101,143),1,tint)
            rect((72,141,116,145),2,tint)
            rect((123,87,166,156),9,tint)
            rect((127,91,162,152),6,WHITE)
            rect((138,146,151,149),2,tint)
            if active:
                stroke((77,92,89,103,110,81),tint,6)
                stroke((135,120,142,127,155,112),tint,4)
            elif kind == "paused":
                for x in (81,96):
                    rect((x,79,x+8,106),3,tint)
            else:
                for radius in (11,20,29):
                    d.arc(points(94-radius,108-radius,94+radius,108+radius),222,318,fill=tint,width=round(k*4))
                d.ellipse(points(91,104,97,110),fill=tint)
        return picture(self.px(size),self.px(size),draw)

    def show(self,mode,code=None,chat=False):
        changed = mode != self.mode
        self.mode = mode
        active = mode in ("scan","paired")
        trusted = mode in ("paired","paused")
        self.lock(active)
        self.button.configure(text="暂停共享" if active else "恢复共享" if trusted else "开启配对")
        self.revoke_button.configure(state="normal" if trusted else "disabled")
        if trusted:
            self.place(self.revoke_button,701,519,103,36)
        else:
            self.revoke_button.place_forget()
        title,chip,fg,bg = {
            "ready":("连接你的手机","未配对",SUB,"#e4e8ef"),
            "scan":("","等待扫码",BLUE,"#dcedff"),
            "paused":("已保留手机配对","已暂停","#965904","#fff0d5"),
            "paired":("手机已配对","可续聊" if chat else "只读共享","#087749","#d8f4e6"),
        }[mode]
        self.badge.configure(text="●  "+chip,fg=fg,image=self.rounded(132,34,17,bg))
        self.heading.configure(text=title)
        if code:
            qr = qrcode.QRCode(border=4)
            qr.add_data(code)
            matrix = qr.get_matrix()
            n = len(matrix)
            scale = self.px(300)//n
            image = Image.new("L",(n,n))
            image.putdata([0 if bit else 255 for row in matrix for bit in row])
            self.graphic.art = ImageTk.PhotoImage(image.resize((scale*n,scale*n),Image.Resampling.NEAREST))
            self.graphic.place_configure(y=self.px(12)-self.left.inset)
            self.heading.place_forget()
        else:
            if changed or not hasattr(self.graphic,"art"):
                self.graphic.art = self.illustration(mode,202)
            self.graphic.place_configure(y=0)
            self.place(self.heading,14,263,330,34)
        self.graphic.configure(image=self.graphic.art)
        if mode == "ready":
            self.status.configure(text="在手机的「桌面对话」中扫码。\n配对一次，下次打开就能连接。")
        if mode == "paused":
            self.status.configure(text="共享已暂停，手机暂时无法访问。\n恢复共享后无需再次扫码。")
