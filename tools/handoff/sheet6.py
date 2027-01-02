import sys; from PIL import Image
out,h=sys.argv[1],int(sys.argv[2]); ims=[Image.open(f).convert('RGB') for f in sys.argv[3:]]; ims=[i.resize((round(i.width*h/i.height),h),Image.LANCZOS) if i.height>i.width else i.resize((round(i.width*h/i.height),h),Image.LANCZOS) for i in ims]
w=sum(i.width for i in ims)+8*(len(ims)-1); s=Image.new('RGB',(w,h),'white'); x=0
for i in ims: s.paste(i,(x,0)); x+=i.width+8
s.save(out); print(out,s.size)
