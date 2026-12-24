// Rick's hands on this PC (D150): reads the names of the controls in other programs' windows through Windows' own
// accessibility interface (UI Automation) and uses the one it is told to. Its own process, because a program that does
// not answer can block whoever asks it; Rick then ends this helper and starts a new one.
//
// It decides nothing: which control, whether it may be used and whether the user has to say yes first is decided in
// Rick (core/pc/PcDesk.kt). What it does make sure of itself, right before acting: the window is still the one in
// front, the control still has the name Rick saw, it is not a password field, and the user has not taken over.
//
// One request per line on standard input, one answer per line on standard output (JSON). It has no window of its own
// (but the ring of "Göster"), opens no file, makes no connection, keeps no text and sees no keys: it neither hooks the
// keyboard nor reads it. It ends when Rick ends.
//
// The way a control is found again and invoked follows opensky's windows-helper.cs (MIT, Saad Kamal).
//
// Written in C# 5, for the compiler that every Windows has (Framework64\v4.0.30319\csc.exe): nothing is downloaded to build it.
using System;
using System.Collections.Generic;
using System.Collections.Concurrent;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Automation;
using System.Windows.Automation.Text;
using Forms = System.Windows.Forms;

[assembly: AssemblyTitle("Rick'in eli (ekran yardimcisi)")]
[assembly: AssemblyProduct("Rick")]
[assembly: AssemblyVersion("1.0.0.0")]

static class Native
{
    public delegate bool EnumProc(IntPtr hwnd, IntPtr data);
    [StructLayout(LayoutKind.Sequential)] public struct Rect { public int left, top, right, bottom; }
    [StructLayout(LayoutKind.Sequential)] public struct Pixel { public int x, y; }
    [StructLayout(LayoutKind.Sequential)] public struct MouseInput { public int dx, dy, data, flags, time; public IntPtr extra; }
    [StructLayout(LayoutKind.Sequential)] public struct KeyInput { public short vk, scan; public int flags, time; public IntPtr extra; }
    [StructLayout(LayoutKind.Explicit)] public struct InputUnion { [FieldOffset(0)] public MouseInput mouse; [FieldOffset(0)] public KeyInput key; }
    [StructLayout(LayoutKind.Sequential)] public struct Input { public int type; public InputUnion u; }
    [StructLayout(LayoutKind.Sequential)] public struct Memory
    {
        public int length, load; public ulong total, free, pageTotal, pageFree, virtualTotal, virtualFree, extended;
    }

    [DllImport("user32.dll")] public static extern bool EnumWindows(EnumProc proc, IntPtr data);
    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
    [DllImport("user32.dll")] public static extern int GetWindowThreadProcessId(IntPtr h, out int pid);
    [DllImport("user32.dll")] public static extern bool IsWindow(IntPtr h);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32.dll")] public static extern bool IsWindowEnabled(IntPtr h);
    [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr h);
    [DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr h);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowText(IntPtr h, StringBuilder s, int max);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetClassName(IntPtr h, StringBuilder s, int max);
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out Rect r);
    [DllImport("user32.dll", EntryPoint = "GetWindowLongW")] public static extern int GetWindowLong(IntPtr h, int index);
    [DllImport("user32.dll", EntryPoint = "SetWindowLongW")] public static extern int SetWindowLong(IntPtr h, int index, int value);
    [DllImport("user32.dll")] public static extern IntPtr GetWindow(IntPtr h, int cmd);
    [DllImport("user32.dll")] public static extern IntPtr GetAncestor(IntPtr h, int flags);
    [DllImport("user32.dll")] public static extern IntPtr WindowFromPoint(Pixel p);
    [DllImport("user32.dll")] public static extern bool ShowWindowAsync(IntPtr h, int cmd);
    [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr after, int x, int y, int w, int hh, int flags);
    [DllImport("user32.dll", EntryPoint = "PostMessageW")] public static extern bool PostMessage(IntPtr h, int msg, IntPtr w, IntPtr l);
    [DllImport("user32.dll")] public static extern IntPtr MonitorFromWindow(IntPtr h, int flags);
    [DllImport("user32.dll", SetLastError = true)] public static extern int SendInput(int count, Input[] inputs, int size);
    [DllImport("user32.dll")] public static extern bool GetCursorPos(out Pixel p);
    [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] public static extern short GetAsyncKeyState(int vk);
    [DllImport("user32.dll")] public static extern bool RegisterHotKey(IntPtr h, int id, int mods, int vk);
    [DllImport("user32.dll")] public static extern bool UnregisterHotKey(IntPtr h, int id);
    [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr value);
    [DllImport("dwmapi.dll")] public static extern int DwmGetWindowAttribute(IntPtr h, int attribute, out int value, int size);
    [DllImport("dwmapi.dll", EntryPoint = "DwmGetWindowAttribute")] public static extern int DwmGetWindowRect(IntPtr h, int attribute, out Rect value, int size);
    [DllImport("kernel32.dll", SetLastError = true)] public static extern IntPtr OpenProcess(int access, bool inherit, int pid);
    [DllImport("kernel32.dll")] public static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] public static extern bool QueryFullProcessImageName(IntPtr h, int flags, StringBuilder name, ref int size);
    [DllImport("kernel32.dll")] public static extern bool GlobalMemoryStatusEx(ref Memory m);
    [DllImport("advapi32.dll", SetLastError = true)] public static extern bool OpenProcessToken(IntPtr process, int access, out IntPtr token);
    [DllImport("advapi32.dll", SetLastError = true)] public static extern bool GetTokenInformation(IntPtr token, int what, out int value, int size, out int needed);
}

/// Why something was left undone; the text goes to the user.
class Refuse : Exception { public Refuse(string why) : base(why) { } }
/// The user pressed Esc or took the mouse.
class Stopped : Exception { }

static class Win
{
    public static string Text(IntPtr h) { var s = new StringBuilder(512); Native.GetWindowText(h, s, s.Capacity); return s.ToString(); }
    public static string Class(IntPtr h) { var s = new StringBuilder(256); Native.GetClassName(h, s, s.Capacity); return s.ToString(); }
    public static int Pid(IntPtr h) { int pid; Native.GetWindowThreadProcessId(h, out pid); return pid; }

    static readonly Dictionary<int, KeyValuePair<string, bool>> programs = new Dictionary<int, KeyValuePair<string, bool>>();

    /// The program's file name without ".exe" and whether it runs as administrator while this helper does not.
    public static KeyValuePair<string, bool> Program(int pid)
    {
        KeyValuePair<string, bool> known;
        if (programs.TryGetValue(pid, out known)) return known;
        string exe = "";
        bool admin = false;
        IntPtr p = Native.OpenProcess(0x1000 /* query limited */, false, pid);
        if (p != IntPtr.Zero)
        {
            var s = new StringBuilder(1024);
            int n = s.Capacity;
            if (Native.QueryFullProcessImageName(p, 0, s, ref n)) exe = Path.GetFileNameWithoutExtension(s.ToString()).ToLowerInvariant();
            admin = !Elevated(Process.GetCurrentProcess().Handle, true) && Elevated(p, true);
            Native.CloseHandle(p);
        }
        var r = new KeyValuePair<string, bool>(exe, admin);
        if (programs.Count > 500) programs.Clear();
        programs[pid] = r;
        return r;
    }

    /// A process whose token cannot be read is one we may not touch either: [unknown].
    static bool Elevated(IntPtr process, bool unknown)
    {
        IntPtr token;
        if (!Native.OpenProcessToken(process, 0x0008 /* query */, out token)) return unknown;
        int value, needed;
        bool ok = Native.GetTokenInformation(token, 20 /* TokenElevation */, out value, 4, out needed);
        Native.CloseHandle(token);
        return ok ? value != 0 : unknown;
    }

    public static Rectangle Box(IntPtr h)
    {
        Native.Rect r;
        if (Native.DwmGetWindowRect(h, 9 /* visible frame */, out r, 16) != 0 && !Native.GetWindowRect(h, out r)) return Rectangle.Empty;
        return Rectangle.FromLTRB(r.left, r.top, r.right, r.bottom);
    }

    static bool Hidden(IntPtr h) { int cloaked; return Native.DwmGetWindowAttribute(h, 14, out cloaked, 4) == 0 && cloaked != 0; }

    static readonly HashSet<string> Shell = new HashSet<string> { "Progman", "WorkerW", "Shell_TrayWnd", "Shell_SecondaryTrayWnd", "NotifyIconOverflowWindow", "TopLevelWindowForOverflowXamlIsland", "XamlExplorerHostIslandWindow", "Windows.UI.Core.CoreWindow" };

    /// A window the user would call one: it is on the taskbar, or a question box of such a window.
    public static bool Real(IntPtr h, int self)
    {
        if (!Native.IsWindowVisible(h) || Hidden(h)) return false;
        int pid = Pid(h);
        if (pid == self || pid == Process.GetCurrentProcess().Id || pid == 0) return false;
        int ex = Native.GetWindowLong(h, -20);
        if ((ex & 0x80) != 0 && (ex & 0x40000) == 0) return false; // a tool window
        if ((ex & 0x08000000) != 0) return false; // never takes the keyboard: an overlay
        if (Text(h).Length == 0 || Shell.Contains(Class(h))) return false;
        if (Native.IsIconic(h)) return true;
        var b = Box(h);
        return b.Width > 60 && b.Height > 40;
    }

    /// From front to back.
    public static List<IntPtr> All(int self)
    {
        var list = new List<IntPtr>();
        Native.EnumWindows(delegate(IntPtr h, IntPtr d) { if (Real(h, self)) list.Add(h); return true; }, IntPtr.Zero);
        return list;
    }

    public static IntPtr Front(int self)
    {
        foreach (var h in All(self)) if (!Native.IsIconic(h)) return h;
        return IntPtr.Zero;
    }

    public static Dictionary<string, object> Describe(IntPtr h)
    {
        var p = Program(Pid(h));
        var b = Box(h);
        return new Dictionary<string, object> {
            { "id", h.ToInt64().ToString() }, { "title", Text(h) }, { "exe", p.Key }, { "admin", p.Value },
            { "x", b.X }, { "y", b.Y }, { "w", b.Width }, { "h", b.Height }, { "min", Native.IsIconic(h) }
        };
    }

    /// Brings [h] to the front. Windows lets the program with the last input do that, so an empty one is sent first.
    public static void Activate(IntPtr h)
    {
        if (!Native.IsWindow(h)) throw new Refuse("O pencere artık açık değil.");
        if (Native.IsIconic(h)) { Native.ShowWindowAsync(h, 9); Wait(delegate { return !Native.IsIconic(h); }, 1500); }
        if (IsFront(h)) return;
        for (int i = 0; i < 3; i++)
        {
            var nothing = new Native.Input[1];
            nothing[0].type = 0;
            Native.SendInput(1, nothing, Marshal.SizeOf(typeof(Native.Input)));
            Native.SetForegroundWindow(h);
            if (Wait(delegate { return IsFront(h); }, 500)) { Thread.Sleep(60); return; }
        }
        throw new Refuse("Pencereyi öne getiremedim; bir kez tıklayıp yeniden deneyin.");
    }

    /// [h] itself, or a question box that it opened, has the keyboard.
    public static bool IsFront(IntPtr h)
    {
        var f = Native.GetForegroundWindow();
        return f == h || (f != IntPtr.Zero && (Native.GetAncestor(f, 3 /* root owner */) == h));
    }

    public static bool Wait(Func<bool> done, int ms)
    {
        var t = Stopwatch.StartNew();
        while (true)
        {
            if (done()) return true;
            if (t.ElapsedMilliseconds >= ms) return false;
            Thread.Sleep(15);
        }
    }
}

/// Esc and the user's own hand on the mouse, while Rick works. No keyboard hook: Esc is a hot key only for that time.
static class Guard
{
    static volatile bool active, stopped, watchMouse;
    static Native.Pixel last;
    static int moved, quietUntil;
    public static Action<string> Tell;

    public static void Begin(bool mouse)
    {
        stopped = false;
        Native.GetCursorPos(out last);
        moved = 0;
        // The hand that just pressed "Gönder" may still be leaving the mouse.
        quietUntil = Environment.TickCount + 900;
        watchMouse = mouse;
        active = true;
        Ui.Post(delegate { Native.RegisterHotKey(Ui.Handle, 1, 0x4000 /* no repeat */, 0x1B); });
    }

    public static void End()
    {
        active = false;
        stopped = false;
        Ui.Post(delegate { Native.UnregisterHotKey(Ui.Handle, 1); });
    }

    /// Lets go of Esc for as long as [what] takes: Rick presses it itself.
    public static void WithoutKey(Action what)
    {
        using (var done = new ManualResetEvent(false))
        {
            Ui.Post(delegate { Native.UnregisterHotKey(Ui.Handle, 1); done.Set(); });
            done.WaitOne(1000);
        }
        what();
        Thread.Sleep(120);
        if (active) Ui.Post(delegate { if (active) Native.RegisterHotKey(Ui.Handle, 1, 0x4000, 0x1B); });
    }

    public static void Stop(string why)
    {
        if (!active || stopped) return;
        stopped = true;
        if (Tell != null) Tell(why);
    }

    public static void Check() { if (stopped) throw new Stopped(); }

    /// Where Rick itself put the mouse is not the user's move.
    public static void Placed(int x, int y) { last.x = x; last.y = y; moved = 0; }

    /// Every 50 ms. A nudged desk is not a hand: it takes a real movement.
    public static void Tick()
    {
        if (!active || !watchMouse || stopped || Hand.Busy) return;
        Native.Pixel now;
        if (!Native.GetCursorPos(out now)) return;
        int d = Math.Abs(now.x - last.x) + Math.Abs(now.y - last.y);
        last = now;
        if (Environment.TickCount - quietUntil < 0) return;
        moved = d == 0 ? Math.Max(0, moved - 20) : moved + d;
        if (moved > 120) Stop("mouse");
    }
}

/// Mouse and keyboard as Windows offers them to programs.
static class Hand
{
    public static volatile bool Busy;
    static readonly int Size = Marshal.SizeOf(typeof(Native.Input));

    static Native.Input Key(int vk, bool up)
    {
        var i = new Native.Input { type = 1 };
        i.u.key.vk = (short)vk;
        i.u.key.flags = (up ? 2 : 0) | (vk == 0x25 || vk == 0x27 || vk == 0x24 || vk == 0x23 || vk == 0x21 || vk == 0x22 ? 1 : 0);
        return i;
    }

    static Native.Input Char(char c, bool up)
    {
        var i = new Native.Input { type = 1 };
        i.u.key.scan = (short)c;
        i.u.key.flags = 4 | (up ? 2 : 0);
        return i;
    }

    static void Send(params Native.Input[] list)
    {
        if (Native.SendInput(list.Length, list, Size) != list.Length) throw new Refuse("Windows tuşları bu programa göndermeme izin vermiyor.");
    }

    /// All keys down in order, then up in reverse.
    public static void Chord(params int[] keys)
    {
        var list = new List<Native.Input>();
        foreach (int k in keys) list.Add(Key(k, false));
        for (int i = keys.Length - 1; i >= 0; i--) list.Add(Key(keys[i], true));
        Send(list.ToArray());
    }

    public static void Letter(char c)
    {
        if (c == '\r') return;
        if (c == '\n') { Chord(0x0D); return; }
        if (c == '\t') { Send(Char(' ', false), Char(' ', true)); return; }
        Send(Char(c, false), Char(c, true));
    }

    static void Mouse(int flags, int data)
    {
        var i = new Native.Input { type = 0 };
        i.u.mouse.flags = flags;
        i.u.mouse.data = data;
        Send(i);
    }

    static void At(int x, int y, Action what)
    {
        Native.Pixel before;
        Native.GetCursorPos(out before);
        Busy = true;
        try
        {
            Native.SetCursorPos(x, y);
            Thread.Sleep(40);
            Native.Pixel there;
            Native.GetCursorPos(out there);
            // The user moved it in that moment: no click somewhere else.
            if (Math.Abs(there.x - x) > 3 || Math.Abs(there.y - y) > 3) throw new Stopped();
            what();
            Thread.Sleep(60);
            Native.SetCursorPos(before.x, before.y);
            Guard.Placed(before.x, before.y);
        }
        finally { Busy = false; }
    }

    public static void Click(int x, int y) { At(x, y, delegate { Mouse(2, 0); Thread.Sleep(30); Mouse(4, 0); }); }
    public static void Wheel(int x, int y, int notches)
    {
        At(x, y, delegate { for (int i = 0; i < Math.Abs(notches); i++) { Mouse(0x0800, notches > 0 ? 120 : -120); Thread.Sleep(12); } });
    }
}

/// The controls of a window, by name.
static class Eye
{
    class Look { public IntPtr window; public Dictionary<string, AutomationElement> elements = new Dictionary<string, AutomationElement>(); public Dictionary<string, string> names = new Dictionary<string, string>(); }

    static Look seen;
    static int looks;
    const int MostElements = 4000;

    static readonly Dictionary<int, string> Roles = new Dictionary<int, string> {
        { ControlType.Button.Id, "BUTTON" }, { ControlType.SplitButton.Id, "BUTTON" }, { ControlType.Hyperlink.Id, "LINK" }, { ControlType.CheckBox.Id, "CHECK" },
        { ControlType.RadioButton.Id, "RADIO" }, { ControlType.TabItem.Id, "TAB" }, { ControlType.MenuItem.Id, "MENU" }, { ControlType.ListItem.Id, "ITEM" },
        { ControlType.TreeItem.Id, "ITEM" }, { ControlType.DataItem.Id, "ITEM" }, { ControlType.Edit.Id, "FIELD" }, { ControlType.ComboBox.Id, "FIELD" },
        { ControlType.Document.Id, "FIELD" }, { ControlType.Text.Id, "OTHER" }, { ControlType.HeaderItem.Id, "ITEM" }
    };

    static CacheRequest Cache()
    {
        var c = new CacheRequest();
        c.Add(AutomationElement.NameProperty);
        c.Add(AutomationElement.ControlTypeProperty);
        c.Add(AutomationElement.IsEnabledProperty);
        c.Add(AutomationElement.IsOffscreenProperty);
        c.Add(AutomationElement.IsPasswordProperty);
        c.Add(AutomationElement.BoundingRectangleProperty);
        c.Add(AutomationElement.ProcessIdProperty);
        c.Add(AutomationElement.IsTextPatternAvailableProperty);
        c.Add(AutomationElement.IsValuePatternAvailableProperty);
        c.Add(ValuePattern.IsReadOnlyProperty);
        c.Add(TogglePattern.ToggleStateProperty);
        c.Add(SelectionItemPattern.IsSelectedProperty);
        c.AutomationElementMode = AutomationElementMode.Full;
        return c;
    }

    static Condition Wanted()
    {
        var types = new List<Condition>();
        foreach (var t in new[] { ControlType.Button, ControlType.SplitButton, ControlType.Hyperlink, ControlType.CheckBox, ControlType.RadioButton, ControlType.TabItem, ControlType.MenuItem,
            ControlType.ListItem, ControlType.TreeItem, ControlType.DataItem, ControlType.HeaderItem, ControlType.Edit, ControlType.ComboBox, ControlType.Document, ControlType.Text })
            types.Add(new PropertyCondition(AutomationElement.ControlTypeProperty, t));
        return new AndCondition(new OrCondition(types.ToArray()), Automation.ControlViewCondition);
    }

    /// The window and the menus it has open, which are windows of their own.
    static List<IntPtr> Roots(IntPtr h)
    {
        var list = new List<IntPtr>();
        int pid = Win.Pid(h);
        Native.EnumWindows(delegate(IntPtr o, IntPtr d)
        {
            if (o == h) return false;
            if (Win.Pid(o) == pid && Native.IsWindowVisible(o) && (Win.Class(o) == "#32768" || Win.Text(o).Length == 0))
            {
                var b = Win.Box(o);
                if (b.Width > 30 && b.Height > 20) list.Add(o);
            }
            return list.Count < 6;
        }, IntPtr.Zero);
        list.Add(h);
        return list;
    }

    public static Dictionary<string, object> See(IntPtr h, bool links)
    {
        List<object> rows = null;
        Look look = null;
        // A browser builds the page's part of this tree only once somebody asks for it; its own toolbar is there before.
        bool browser = Win.Class(h).StartsWith("Chrome_WidgetWin") || Win.Class(h).StartsWith("Mozilla");
        var waited = Stopwatch.StartNew();
        int most = !browser ? 400 : pagesSeen.Contains(h) ? 1200 : 6000;
        while (true)
        {
            look = new Look { window = h };
            rows = new List<object>();
            foreach (var root in Roots(h)) Read(root, look, rows, links);
            bool ready = browser ? PageReady(h) : rows.Count >= 3;
            if (ready && browser && pagesSeen.Add(h)) { Thread.Sleep(250); continue; } // the first parts are there: once more for the rest
            if (ready || waited.ElapsedMilliseconds >= most) break;
            Guard.Check();
            Thread.Sleep(browser ? 250 : 120);
        }
        seen = look;
        looks++;
        return new Dictionary<string, object> { { "look", looks.ToString() }, { "window", Win.Describe(h) }, { "elements", rows } };
    }

    /// Windows whose page has answered once; an empty page there is an empty page.
    static readonly HashSet<IntPtr> pagesSeen = new HashSet<IntPtr>();

    static bool PageReady(IntPtr h)
    {
        try
        {
            var pages = AutomationElement.FromHandle(h).FindAll(TreeScope.Descendants, new PropertyCondition(AutomationElement.ControlTypeProperty, ControlType.Document));
            foreach (AutomationElement d in pages) if (!d.Current.IsOffscreen && TreeWalker.ControlViewWalker.GetFirstChild(d) != null) return true;
        }
        catch (ElementNotAvailableException) { }
        catch (InvalidOperationException) { }
        catch (COMException) { }
        return false;
    }

    static void Read(IntPtr h, Look look, List<object> rows, bool links)
    {
        AutomationElementCollection found;
        try { using (Cache().Activate()) found = AutomationElement.FromHandle(h).FindAll(TreeScope.Descendants, Wanted()); }
        catch (ElementNotAvailableException) { return; }
        catch (ArgumentException) { return; }
        catch (InvalidOperationException) { return; }
        catch (COMException) { return; }
        int self = Process.GetCurrentProcess().Id, asked = 0;
        foreach (AutomationElement e in found)
        {
            if (rows.Count >= MostElements) return;
            try
            {
                var c = e.Cached;
                // Password fields are not even mentioned.
                if (c.IsPassword || c.ProcessId == self) continue;
                string name = (c.Name ?? "").Trim();
                string role;
                if (!Roles.TryGetValue(c.ControlType.Id, out role)) continue;
                if (role == "FIELD")
                {
                    object ro = e.GetCachedPropertyValue(ValuePattern.IsReadOnlyProperty, true);
                    bool writable = ro is bool && !(bool)ro;
                    // A web page is a "document" too; one that can be written in is a field.
                    if (c.ControlType == ControlType.Document && !writable) continue;
                    if (name.Length == 0) name = Label(e);
                }
                if (name.Length == 0) continue;
                var b = c.BoundingRectangle;
                if (b.IsEmpty || Double.IsInfinity(b.Width)) b = System.Windows.Rect.Empty;
                bool off = c.IsOffscreen || b.IsEmpty || b.Width < 1 || b.Height < 1;
                string id = rows.Count.ToString();
                var row = new Dictionary<string, object> {
                    { "id", id }, { "role", role }, { "name", name.Length > 200 ? name.Substring(0, 200) : name },
                    { "x", off && b.IsEmpty ? 0 : (int)b.X }, { "y", off && b.IsEmpty ? 0 : (int)b.Y }, { "w", b.IsEmpty ? 0 : (int)b.Width }, { "h", b.IsEmpty ? 0 : (int)b.Height },
                    { "enabled", c.IsEnabled }, { "seen", !off }
                };
                object t = e.GetCachedPropertyValue(TogglePattern.ToggleStateProperty, true);
                object s = e.GetCachedPropertyValue(SelectionItemPattern.IsSelectedProperty, true);
                if (t is ToggleState) row["on"] = (ToggleState)t == ToggleState.On;
                else if (s is bool && (role == "TAB" || role == "RADIO" || role == "ITEM")) row["on"] = (bool)s;
                if (links && role == "LINK" && asked < 600)
                {
                    asked++;
                    var url = e.GetCurrentPropertyValue(ValuePattern.ValueProperty, true) as string;
                    if (!String.IsNullOrEmpty(url)) row["url"] = url.Length > 300 ? url.Substring(0, 300) : url;
                }
                look.elements[id] = e;
                look.names[id] = name;
                rows.Add(row);
            }
            catch (ElementNotAvailableException) { }
            catch (COMException) { }
        }
    }

    /// The text beside a field that has no name of its own.
    static string Label(AutomationElement e)
    {
        try
        {
            var l = e.GetCurrentPropertyValue(AutomationElement.LabeledByProperty, true) as AutomationElement;
            if (l != null) return (l.Current.Name ?? "").Trim();
            return (e.Current.HelpText ?? "").Trim();
        }
        catch (Exception) { return ""; }
    }

    /// The control Rick saw as [id], checked again: same name, still usable, no password field.
    static AutomationElement Again(string look, string id, string name)
    {
        AutomationElement e;
        if (seen == null || look != looks.ToString() || !seen.elements.TryGetValue(id, out e)) throw new Refuse("Ekran değişti; yeniden bakmam gerekiyor.");
        try
        {
            var c = e.Current;
            string now = (c.Name ?? "").Trim();
            if (now.Length > 200) now = now.Substring(0, 200);
            if (now != name && !(now.Length == 0 && seen.names[id] == name)) throw new Refuse("Ekran değişti; o düğme artık aynı düğme değil.");
            if (c.IsPassword) throw new Refuse("Şifre alanlarına dokunmuyorum.");
            if (!c.IsEnabled) throw new Refuse("O düğme şu an basılamaz durumda.");
            return e;
        }
        catch (ElementNotAvailableException) { throw new Refuse("Ekran değişti; o düğme artık yok."); }
    }

    static System.Windows.Rect IntoView(AutomationElement e)
    {
        object p;
        if ((e.Current.IsOffscreen || e.Current.BoundingRectangle.IsEmpty) && e.TryGetCurrentPattern(ScrollItemPattern.Pattern, out p))
        {
            try { ((ScrollItemPattern)p).ScrollIntoView(); Thread.Sleep(250); } catch (InvalidOperationException) { } catch (COMException) { }
        }
        return e.Current.BoundingRectangle;
    }

    /// Runs [what] but does not wait forever: a button that opens a question box answers only when the box is closed.
    static void Bounded(Action what)
    {
        Exception wrong = null;
        var t = new Thread(delegate() { try { what(); } catch (Exception x) { wrong = x; } });
        t.IsBackground = true;
        t.SetApartmentState(ApartmentState.MTA);
        t.Start();
        t.Join(2500);
        if (wrong != null) throw wrong;
    }

    public static void Press(string look, string id, string name, IntPtr back, int self)
    {
        var e = Again(look, id, name);
        Win.Activate(seen.window);
        Guard.Check();
        object p;
        var type = e.Current.ControlType;
        if (type == ControlType.Edit || type == ControlType.Document) { e.SetFocus(); return; }
        var box = IntoView(e);
        Guard.Check();
        try
        {
            if (e.TryGetCurrentPattern(InvokePattern.Pattern, out p)) { Bounded(delegate { ((InvokePattern)p).Invoke(); }); return; }
            if (e.TryGetCurrentPattern(TogglePattern.Pattern, out p)) { Bounded(delegate { ((TogglePattern)p).Toggle(); }); return; }
            if (type != ControlType.ListItem && type != ControlType.TreeItem && type != ControlType.DataItem && e.TryGetCurrentPattern(SelectionItemPattern.Pattern, out p)) { Bounded(delegate { ((SelectionItemPattern)p).Select(); }); return; }
            if (e.TryGetCurrentPattern(ExpandCollapsePattern.Pattern, out p))
            {
                var x = (ExpandCollapsePattern)p;
                bool open = x.Current.ExpandCollapseState == ExpandCollapseState.Expanded;
                if (x.Current.ExpandCollapseState != ExpandCollapseState.LeafNode) { Bounded(delegate { if (open) x.Collapse(); else x.Expand(); }); return; }
            }
        }
        catch (InvalidOperationException) { /* the program does not do it this way: the mouse then */ }
        catch (COMException) { }
        catch (ElementNotAvailableException) { return; /* it was pressed and went away with its page */ }
        if (box.IsEmpty || box.Width < 1) throw new Refuse("O düğme ekranda görünmüyor.");
        ClickAt((int)(box.X + box.Width / 2), (int)(box.Y + box.Height / 2), seen.window);
    }

    /// A real click, only where the window itself is what lies under the mouse.
    public static void ClickAt(int x, int y, IntPtr window)
    {
        Win.Activate(window);
        Guard.Check();
        var under = Native.WindowFromPoint(new Native.Pixel { x = x, y = y });
        if (under == IntPtr.Zero || (Native.GetAncestor(under, 2) != window && Win.Pid(under) != Win.Pid(window))) throw new Refuse("O yerin üstünü başka bir pencere kapatıyor.");
        try
        {
            var e = AutomationElement.FromPoint(new System.Windows.Point(x, y));
            if (e != null && e.Current.IsPassword) throw new Refuse("Şifre alanlarına dokunmuyorum.");
        }
        catch (ElementNotAvailableException) { }
        catch (COMException) { }
        Hand.Click(x, y);
    }

    static string Value(AutomationElement e)
    {
        object p;
        try
        {
            if (e.TryGetCurrentPattern(ValuePattern.Pattern, out p)) { var v = ((ValuePattern)p).Current.Value; if (!String.IsNullOrEmpty(v)) return v; }
            if (e.TryGetCurrentPattern(TextPattern.Pattern, out p)) return ((TextPattern)p).DocumentRange.GetText(200000);
        }
        catch (Exception) { }
        return null;
    }

    static string Plain(string s) { var b = new StringBuilder(); foreach (char c in s) if (!Char.IsWhiteSpace(c) && c != '\u200B' && c != '\uFEFF') b.Append(c); return b.ToString(); }

    /// Types [text] letter by letter; stops when another window or field comes in between. True: read back and right.
    public static bool? Type(IntPtr window, string look, string id, string name, string text, bool replace)
    {
        AutomationElement field = null;
        if (id != null) { field = Again(look, id, name); window = seen.window; }
        Win.Activate(window);
        Guard.Check();
        if (field != null)
        {
            IntoView(field);
            try { field.SetFocus(); } catch (InvalidOperationException) { }
            if (!Win.Wait(delegate { return Within(field); }, 700))
            {
                var b = field.Current.BoundingRectangle;
                if (b.IsEmpty) throw new Refuse("O yazı alanına giremedim.");
                ClickAt((int)(b.X + Math.Min(b.Width / 2, 60)), (int)(b.Y + b.Height / 2), window);
                if (!Win.Wait(delegate { return Within(field); }, 700)) throw new Refuse("O yazı alanına giremedim.");
            }
        }
        var focus = Focused(window);
        if (field == null && !Writable(focus)) throw new Refuse("İmleç bir yazı alanında değil. Yazılacak yere bir kez tıklayıp yeniden söyleyin.");
        string before = Value(focus) ?? "";
        if (replace && before.Length > 0) { Hand.Chord(0x11, 0x41); Thread.Sleep(60); }
        int n = 0;
        foreach (char c in text)
        {
            Guard.Check();
            if (n++ % 8 == 0)
            {
                if (!Win.IsFront(window)) throw new Refuse("Yazarken başka bir pencere öne geçti, o yüzden durdum. Yazının bir kısmı girmiş olabilir.");
                if (n > 1 && Focused(window) == null) throw new Refuse("İmleç yazı alanından çıktı, o yüzden durdum. Yazının bir kısmı girmiş olabilir.");
            }
            Hand.Letter(c);
            Thread.Sleep(4);
        }
        string want = Plain(text);
        string got = null;
        Win.Wait(delegate { got = Value(field ?? focus); return got != null && Plain(got).Contains(want); }, 900);
        if (got == null) return null;
        return Plain(got).Contains(want);
    }

    static bool Within(AutomationElement field)
    {
        try
        {
            if (field.Current.HasKeyboardFocus) return true;
            var f = AutomationElement.FocusedElement;
            for (int i = 0; i < 6 && f != null; i++) { if (Automation.Compare(f, field)) return true; f = TreeWalker.ControlViewWalker.GetParent(f); }
        }
        catch (Exception) { }
        return false;
    }

    /// What has the keyboard in [window]; a password field is refused.
    static AutomationElement Focused(IntPtr window)
    {
        AutomationElement f = null;
        try { f = AutomationElement.FocusedElement; } catch (Exception) { }
        if (f == null) return null;
        try { if (f.Current.IsPassword) throw new Refuse("Şifre alanlarına yazmıyorum."); } catch (ElementNotAvailableException) { return null; }
        return f;
    }

    static bool Writable(AutomationElement f)
    {
        if (f == null) return false;
        try
        {
            var t = f.Current.ControlType;
            object ro = f.GetCurrentPropertyValue(ValuePattern.IsReadOnlyProperty, true);
            if (ro is bool) return !(bool)ro;
            return t == ControlType.Edit || (t == ControlType.Document && !Win.Class(Native.GetForegroundWindow()).StartsWith("Chrome_WidgetWin"));
        }
        catch (Exception) { return false; }
    }

    /// Scrolls the biggest part of the window that can be scrolled. False: it did not move, the end is reached.
    public static bool? Scroll(IntPtr h, string how)
    {
        Win.Activate(h);
        Guard.Check();
        AutomationElement best = null;
        double size = 0;
        try
        {
            var all = AutomationElement.FromHandle(h).FindAll(TreeScope.Subtree, new PropertyCondition(ScrollPattern.VerticallyScrollableProperty, true));
            foreach (AutomationElement e in all)
            {
                var b = e.Current.BoundingRectangle;
                if (b.IsEmpty || e.Current.IsOffscreen) continue;
                if (b.Width * b.Height > size) { size = b.Width * b.Height; best = e; }
            }
        }
        catch (ElementNotAvailableException) { }
        catch (COMException) { }
        bool down = how == "DOWN" || how == "BOTTOM", far = how == "BOTTOM" || how == "TOP";
        object p;
        if (best != null && best.TryGetCurrentPattern(ScrollPattern.Pattern, out p))
        {
            var s = (ScrollPattern)p;
            double was = s.Current.VerticalScrollPercent;
            if (was >= 0 && ((down && was > 99.8) || (!down && was < 0.05))) return false;
            try
            {
                if (far) s.SetScrollPercent(ScrollPattern.NoScroll, down ? 100 : 0);
                else s.ScrollVertical(down ? ScrollAmount.LargeIncrement : ScrollAmount.LargeDecrement);
                if (Win.Wait(delegate { return Math.Abs(s.Current.VerticalScrollPercent - was) > 0.01; }, 600)) return true;
            }
            catch (InvalidOperationException) { }
            catch (COMException) { }
        }
        // The wheel, over the middle of that part (or of the window).
        var box = best != null ? best.Current.BoundingRectangle : new System.Windows.Rect(Win.Box(h).X, Win.Box(h).Y, Math.Max(1, Win.Box(h).Width), Math.Max(1, Win.Box(h).Height));
        int x = (int)(box.X + box.Width / 2), y = (int)(box.Y + box.Height / 2);
        var under = Native.WindowFromPoint(new Native.Pixel { x = x, y = y });
        if (Win.Pid(under) != Win.Pid(h)) throw new Refuse("Sayfanın üstünü başka bir pencere kapatıyor.");
        using (var a = Shot.Take(h))
        {
            Hand.Wheel(x, y, (down ? -1 : 1) * (far ? 60 : 5));
            Thread.Sleep(far ? 700 : 350);
            using (var b = Shot.Take(h)) return Shot.Differ(a, b);
        }
    }

    /// The words of the page or document in front, without what is typed into password fields (Windows hides those itself).
    public static string PageText(IntPtr h, int max)
    {
        var root = AutomationElement.FromHandle(h);
        AutomationElement best = null;
        double size = 0;
        for (int attempt = 0; attempt < 4 && best == null; attempt++)
        {
            foreach (AutomationElement e in root.FindAll(TreeScope.Descendants, new AndCondition(
                new PropertyCondition(AutomationElement.IsTextPatternAvailableProperty, true),
                new OrCondition(new PropertyCondition(AutomationElement.ControlTypeProperty, ControlType.Document), new PropertyCondition(AutomationElement.ControlTypeProperty, ControlType.Edit)))))
            {
                try
                {
                    if (e.Current.IsPassword || e.Current.IsOffscreen) continue;
                    var b = e.Current.BoundingRectangle;
                    if (!b.IsEmpty && b.Width * b.Height > size) { size = b.Width * b.Height; best = e; }
                }
                catch (ElementNotAvailableException) { }
            }
            if (best == null) Thread.Sleep(400);
        }
        string text = "";
        object p;
        if (best != null && best.TryGetCurrentPattern(TextPattern.Pattern, out p)) try { text = ((TextPattern)p).DocumentRange.GetText(max); } catch (Exception) { }
        if (text.Trim().Length < 80)
        {
            var b = new StringBuilder();
            foreach (AutomationElement e in root.FindAll(TreeScope.Descendants, new PropertyCondition(AutomationElement.ControlTypeProperty, ControlType.Text)))
            {
                try { b.AppendLine(e.Current.Name); } catch (Exception) { }
                if (b.Length > max) break;
            }
            if (b.Length > text.Length) text = b.ToString();
        }
        return text.Length > max ? text.Substring(0, max) : text;
    }

    public static Rectangle Place(string look, string id, string name)
    {
        var e = Again(look, id, name);
        Win.Activate(seen.window);
        var b = IntoView(e);
        if (b.IsEmpty || b.Width < 1) throw new Refuse("O düğme ekranda görünmüyor.");
        return new Rectangle((int)b.X, (int)b.Y, (int)b.Width, (int)b.Height);
    }
}

/// The picture of a window, for programs that name nothing. It goes to Rick over the pipe and is kept nowhere.
static class Shot
{
    public static Bitmap Take(IntPtr h)
    {
        var b = Win.Box(h);
        var screen = Forms.SystemInformation.VirtualScreen;
        b.Intersect(screen);
        if (b.Width < 10 || b.Height < 10) throw new Refuse("Pencere ekranda görünmüyor.");
        var bmp = new Bitmap(b.Width, b.Height, PixelFormat.Format24bppRgb);
        using (var g = Graphics.FromImage(bmp)) g.CopyFromScreen(b.X, b.Y, 0, 0, b.Size);
        return bmp;
    }

    public static bool Differ(Bitmap a, Bitmap b)
    {
        if (a.Size != b.Size) return true;
        int other = 0, all = 0;
        for (int y = 5; y < a.Height; y += 9) for (int x = 5; x < a.Width; x += 13)
        {
            all++;
            var p = a.GetPixel(x, y);
            var q = b.GetPixel(x, y);
            if (Math.Abs(p.R - q.R) + Math.Abs(p.G - q.G) + Math.Abs(p.B - q.B) > 40) other++;
        }
        return other * 200 > all;
    }

    public static string Png(Bitmap b) { using (var m = new MemoryStream()) { b.Save(m, ImageFormat.Png); return Convert.ToBase64String(m.ToArray()); } }
}

/// The ring of "Göster": seen through, clicked through, gone after a few seconds.
class Ring : Forms.Form
{
    readonly Forms.Timer timer = new Forms.Timer();
    int ticks;

    public Ring(Rectangle around)
    {
        FormBorderStyle = Forms.FormBorderStyle.None;
        ShowInTaskbar = false;
        StartPosition = Forms.FormStartPosition.Manual;
        TopMost = true;
        BackColor = Color.Magenta;
        TransparencyKey = Color.Magenta;
        DoubleBuffered = true;
        AutoScaleMode = Forms.AutoScaleMode.None;
        around.Inflate(14, 14);
        Bounds = around;
        timer.Interval = 90;
        timer.Tick += delegate { if (++ticks > 55) { timer.Stop(); Close(); } else Invalidate(); };
        timer.Start();
    }

    protected override bool ShowWithoutActivation { get { return true; } }
    protected override Forms.CreateParams CreateParams { get { var p = base.CreateParams; p.ExStyle |= 0x20 | 0x80 | 0x08000000 | 0x80000; return p; } }

    protected override void OnPaint(Forms.PaintEventArgs e)
    {
        int wide = 4 + (ticks / 5) % 2 * 2;
        using (var dark = new Pen(Color.FromArgb(10, 30, 45), wide + 4)) e.Graphics.DrawRectangle(dark, 6, 6, Width - 13, Height - 13);
        using (var light = new Pen(Color.FromArgb(60, 210, 255), wide)) e.Graphics.DrawRectangle(light, 6, 6, Width - 13, Height - 13);
    }
}

/// The one thread that has Windows messages: the Esc key while Rick works, and the ring.
class Ui : Forms.Form
{
    static Ui me;
    static readonly ManualResetEvent ready = new ManualResetEvent(false);
    public static new IntPtr Handle;

    Ui() { ShowInTaskbar = false; FormBorderStyle = Forms.FormBorderStyle.None; }
    protected override void SetVisibleCore(bool value) { if (!IsHandleCreated) CreateHandle(); base.SetVisibleCore(false); }

    public static void Start()
    {
        var t = new Thread(delegate()
        {
            me = new Ui();
            me.CreateHandle();
            Handle = ((Forms.Control)me).Handle;
            var timer = new Forms.Timer { Interval = 50 };
            timer.Tick += delegate { Guard.Tick(); Watcher.Sample(); };
            timer.Start();
            ready.Set();
            Forms.Application.Run(me);
        });
        t.SetApartmentState(ApartmentState.STA);
        t.IsBackground = true;
        t.Start();
        ready.WaitOne();
    }

    public static void Post(Action a) { me.BeginInvoke(a); }

    protected override void WndProc(ref Forms.Message m)
    {
        if (m.Msg == 0x0312) Guard.Stop("esc");
        base.WndProc(ref m);
    }
}

/// "Beni izle": which control is under each click of the user, and which fields they went into. What they type is not looked at.
static class Watcher
{
    static volatile bool on;
    static bool down;
    static int self;
    static readonly List<object> steps = new List<object>();
    static readonly BlockingCollection<Native.Pixel> clicks = new BlockingCollection<Native.Pixel>();

    public static void Start(int me)
    {
        lock (steps) steps.Clear();
        self = me;
        down = true; // the click that is held down right now is not a step
        on = true;
    }

    public static List<object> End() { on = false; Thread.Sleep(150); lock (steps) return new List<object>(steps); }

    /// Every 50 ms: is the left mouse button down? (No hook; the button only.)
    public static void Sample()
    {
        if (!on) return;
        bool now = (Native.GetAsyncKeyState(1) & 0x8001) != 0;
        if (now && !down) { Native.Pixel p; if (Native.GetCursorPos(out p)) clicks.Add(p); }
        down = now;
    }

    public static void Run()
    {
        foreach (var p in clicks.GetConsumingEnumerable())
        {
            try
            {
                var e = AutomationElement.FromPoint(new System.Windows.Point(p.x, p.y));
                for (int i = 0; i < 5 && e != null; i++)
                {
                    var c = e.Current;
                    if (c.ProcessId == self || c.IsPassword) break;
                    string exe = Win.Program(c.ProcessId).Key, name = (c.Name ?? "").Trim();
                    var t = c.ControlType;
                    bool field = t == ControlType.Edit || t == ControlType.ComboBox;
                    if (name.Length > 0 && (field || t == ControlType.Button || t == ControlType.SplitButton || t == ControlType.Hyperlink || t == ControlType.CheckBox || t == ControlType.RadioButton || t == ControlType.TabItem ||
                        t == ControlType.MenuItem || t == ControlType.ListItem || t == ControlType.TreeItem))
                    {
                        string role = field ? "FIELD" : t == ControlType.Hyperlink ? "LINK" : t == ControlType.CheckBox ? "CHECK" : t == ControlType.RadioButton ? "RADIO" : t == ControlType.TabItem ? "TAB" :
                            t == ControlType.MenuItem ? "MENU" : t == ControlType.ListItem || t == ControlType.TreeItem ? "ITEM" : "BUTTON";
                        lock (steps) if (steps.Count < 40) steps.Add(new Dictionary<string, object> { { "kind", field ? "typed" : "pressed" }, { "exe", exe }, { "role", role }, { "name", name } });
                        break;
                    }
                    e = TreeWalker.ControlViewWalker.GetParent(e);
                }
            }
            catch (Exception) { }
        }
    }
}

static class State
{
    /// Memory and graphics card as Windows counts them. What it does not say is left out.
    public static Dictionary<string, object> Read()
    {
        var r = new Dictionary<string, object>();
        var m = new Native.Memory();
        m.length = Marshal.SizeOf(m);
        if (Native.GlobalMemoryStatusEx(ref m)) { r["memTotal"] = (long)m.total; r["memUsed"] = (long)(m.total - m.free); }
        try { Card(r); } catch (Exception) { }
        try { r["gpuUsed"] = Sum("GPU Adapter Memory", "Dedicated Usage", false); } catch (Exception) { }
        try { r["gpuLoad"] = (int)Math.Min(100, Sum("GPU Engine", "Utilization Percentage", true)); } catch (Exception) { }
        return r;
    }

    /// The card with the most memory of its own (a built-in one beside it has little).
    static void Card(Dictionary<string, object> r)
    {
        long most = -1;
        using (var k = Microsoft.Win32.Registry.LocalMachine.OpenSubKey(@"SYSTEM\CurrentControlSet\Control\Class\{4d36e968-e325-11ce-bfc1-08002be10318}"))
            foreach (var n in k.GetSubKeyNames())
            {
                if (n.Length != 4) continue;
                using (var c = k.OpenSubKey(n))
                {
                    var name = c.GetValue("DriverDesc") as string;
                    object size = c.GetValue("HardwareInformation.qwMemorySize");
                    long bytes = size is long ? (long)size : 0;
                    if (name == null || bytes <= most) continue;
                    most = bytes;
                    r["gpuName"] = name;
                    if (bytes > 0) r["gpuTotal"] = bytes;
                }
            }
    }

    static long Sum(string category, string counter, bool rate)
    {
        var c = new PerformanceCounterCategory(category);
        var list = new List<PerformanceCounter>();
        foreach (var i in c.GetInstanceNames())
        {
            // The busiest kind of work counts as in Task Manager; 3D is the one a game and Rick's brain show up in.
            if (rate && !i.EndsWith("engtype_3D") && !i.Contains("engtype_Compute")) continue;
            list.Add(new PerformanceCounter(category, counter, i, true));
        }
        double sum = 0, top = 0;
        if (rate) { foreach (var p in list) try { p.NextValue(); } catch (Exception) { } Thread.Sleep(400); }
        foreach (var p in list) try { double v = p.NextValue(); sum += v; if (v > top) top = v; } catch (Exception) { }
        foreach (var p in list) p.Dispose();
        // Dedicated memory of the busiest adapter; the load of all programs together.
        return (long)(rate ? sum : top);
    }
}

static class Program
{
    static readonly JavaScriptSerializer json = new JavaScriptSerializer { MaxJsonLength = 1 << 28 };
    static StreamWriter output;

    static void Send(object o) { string s = json.Serialize(o); lock (output) output.WriteLine(s); }

    static string Str(IDictionary<string, object> r, string k) { object v; return r.TryGetValue(k, out v) ? v as string : null; }
    static bool Flag(IDictionary<string, object> r, string k) { object v; return r.TryGetValue(k, out v) && v is bool && (bool)v; }
    static int Int(IDictionary<string, object> r, string k) { object v; return r.TryGetValue(k, out v) && v is int ? (int)v : 0; }

    static IntPtr Window(IDictionary<string, object> r)
    {
        long h;
        if (!Int64.TryParse(Str(r, "window") ?? "", out h) || !Native.IsWindow(new IntPtr(h))) throw new Refuse("O pencere artık açık değil.");
        return new IntPtr(h);
    }

    [MTAThread]
    static int Main()
    {
        // Every place on the screen in its real pixels, also on a second screen with another size of letters.
        try { Native.SetProcessDpiAwarenessContext(new IntPtr(-4)); } catch (EntryPointNotFoundException) { }
        output = new StreamWriter(Console.OpenStandardOutput(), new UTF8Encoding(false)) { AutoFlush = true };
        Ui.Start();
        Guard.Tell = delegate(string why) { Send(new Dictionary<string, object> { { "event", "stop" }, { "why", why } }); };
        var watcher = new Thread(Watcher.Run) { IsBackground = true };
        watcher.SetApartmentState(ApartmentState.MTA);
        watcher.Start();
        var work = new BlockingCollection<Dictionary<string, object>>();
        var worker = new Thread(delegate() { foreach (var r in work.GetConsumingEnumerable()) Answer(r); }) { IsBackground = true };
        worker.SetApartmentState(ApartmentState.MTA);
        worker.Start();
        var input = new StreamReader(Console.OpenStandardInput(), new UTF8Encoding(false));
        Send(new Dictionary<string, object> { { "event", "ready" } });
        string line;
        while ((line = input.ReadLine()) != null)
        {
            Dictionary<string, object> r;
            try { r = json.Deserialize<Dictionary<string, object>>(line); } catch (Exception) { continue; }
            if (r == null) continue;
            // Answered at once, also while something is being typed.
            if (Str(r, "op") == "stop") { Guard.Stop("rick"); continue; }
            work.Add(r);
        }
        return 0;
    }

    static void Answer(Dictionary<string, object> r)
    {
        var a = new Dictionary<string, object> { { "id", r.ContainsKey("id") ? r["id"] : null } };
        try { Do(r, a); a["ok"] = true; }
        catch (Refuse x) { a["refused"] = x.Message; }
        catch (Stopped) { a["stopped"] = true; }
        catch (Exception x) { a["failed"] = x.GetType().Name; }
        try { Back(r); } catch (Exception) { }
        Send(a);
    }

    /// When the user typed the command in Rick and Rick does not cover the window, they get their keyboard back in Rick.
    static void Back(Dictionary<string, object> r)
    {
        int self = Int(r, "self");
        if (self == 0 || !rickHadIt || !Flag(r, "back")) return;
        rickHadIt = false;
        if (rick == IntPtr.Zero || !Native.IsWindow(rick)) return;
        var f = Native.GetForegroundWindow();
        var a = Win.Box(rick);
        var b = Win.Box(f);
        var both = Rectangle.Intersect(a, b);
        if (b.Width * b.Height > 0 && (long)both.Width * both.Height * 5 < (long)b.Width * b.Height) try { Win.Activate(rick); } catch (Refuse) { }
    }

    static IntPtr rick;
    static bool rickHadIt;

    static void Do(Dictionary<string, object> r, Dictionary<string, object> a)
    {
        int self = Int(r, "self");
        var front = Native.GetForegroundWindow();
        if (self != 0 && Win.Pid(front) == self) { rick = front; rickHadIt = true; }
        string op = Str(r, "op");
        if (op != "begin" && op != "end" && op != "watch" && op != "watched" && op != "state") Guard.Check();
        switch (op)
        {
            case "front":
            {
                var h = Win.Front(self);
                a["window"] = h == IntPtr.Zero ? null : Win.Describe(h);
                break;
            }
            case "windows":
            {
                var l = new List<object>();
                foreach (var h in Win.All(self)) l.Add(Win.Describe(h));
                a["windows"] = l;
                break;
            }
            case "look":
            {
                var h = Win.Front(self);
                if (h == IntPtr.Zero) throw new Refuse("Açık bir pencere yok.");
                foreach (var kv in Eye.See(h, Flag(r, "links"))) a[kv.Key] = kv.Value;
                break;
            }
            case "shot":
            {
                var h = Win.Front(self);
                if (h == IntPtr.Zero) throw new Refuse("Açık bir pencere yok.");
                Win.Activate(h);
                Thread.Sleep(120);
                using (var b = Shot.Take(h)) a["png"] = Shot.Png(b);
                a["window"] = Win.Describe(h);
                break;
            }
            case "text": a["text"] = Eye.PageText(Window(r), Math.Max(100, Int(r, "max"))); break;
            case "press": Eye.Press(Str(r, "look"), Str(r, "element"), Str(r, "name"), front, self); break;
            case "click": Eye.ClickAt(Int(r, "x"), Int(r, "y"), Window(r)); break;
            case "type": a["checked"] = Eye.Type(Window(r), Str(r, "look"), Str(r, "element"), Str(r, "name"), Str(r, "text") ?? "", Flag(r, "replace")); break;
            case "scroll": a["checked"] = Eye.Scroll(Window(r), Str(r, "how")); break;
            case "key": Win.Activate(Window(r)); Guard.Check(); Keys(Str(r, "key")); break;
            case "move": a["checked"] = Move(Window(r), Str(r, "how")); break;
            case "desktop": foreach (var h in Win.All(self)) Native.ShowWindowAsync(h, 6); break;
            case "point":
            {
                var at = Str(r, "element") != null ? Eye.Place(Str(r, "look"), Str(r, "element"), Str(r, "name")) : new Rectangle(Int(r, "x"), Int(r, "y"), Int(r, "w"), Int(r, "h"));
                rickHadIt = false; // the window with the ring stays in front
                Ui.Post(delegate { new Ring(at).Show(); });
                break;
            }
            case "state": foreach (var kv in State.Read()) a[kv.Key] = kv.Value; break;
            case "begin": Guard.Begin(Flag(r, "mouse")); break;
            case "end": Guard.End(); break;
            case "watch": Watcher.Start(self); break;
            case "watched": a["steps"] = Watcher.End(); break;
            default: throw new Refuse("Bilinmeyen istek.");
        }
    }

    static void Keys(string k)
    {
        switch (k)
        {
            case "BACK": Hand.Chord(0x12, 0x25); break;
            case "FORWARD": Hand.Chord(0x12, 0x27); break;
            case "NEW_TAB": Hand.Chord(0x11, 0x54); break;
            case "CLOSE_TAB": Hand.Chord(0x11, 0x57); break;
            case "REOPEN_TAB": Hand.Chord(0x11, 0x10, 0x54); break;
            case "NEXT_TAB": Hand.Chord(0x11, 0x09); break;
            case "PREVIOUS_TAB": Hand.Chord(0x11, 0x10, 0x09); break;
            case "REFRESH": Hand.Chord(0x74); break;
            case "FULL_SCREEN": Hand.Chord(0x7A); break;
            case "ENTER": Hand.Chord(0x0D); break;
            case "TAB": Hand.Chord(0x09); break;
            case "SPACE": Hand.Chord(0x20); break;
            case "UNDO": Hand.Chord(0x11, 0x5A); break;
            // Esc is Rick's stop key while it works; it is let go for this one press.
            case "ESCAPE":
                Guard.WithoutKey(delegate { Hand.Chord(0x1B); });
                break;
            default: throw new Refuse("Bu tuşa basmıyorum.");
        }
    }

    static bool? Move(IntPtr h, string how)
    {
        switch (how)
        {
            case "MINIMIZE": Native.ShowWindowAsync(h, 6); return Win.Wait(delegate { return Native.IsIconic(h); }, 1500);
            case "MAXIMIZE": Native.ShowWindowAsync(h, 3); return Win.Wait(delegate { return Native.IsZoomed(h); }, 1500);
            case "RESTORE": Native.ShowWindowAsync(h, 9); Thread.Sleep(200); return !Native.IsIconic(h);
            case "FRONT": Win.Activate(h); return true;
            case "CLOSE": Native.PostMessage(h, 0x0112, new IntPtr(0xF060), IntPtr.Zero); return Win.Wait(delegate { return !Native.IsWindow(h) || !Native.IsWindowVisible(h); }, 2500);
            case "LEFT":
            case "RIGHT":
            {
                if (Native.IsIconic(h) || Native.IsZoomed(h)) { Native.ShowWindowAsync(h, 9); Win.Wait(delegate { return !Native.IsIconic(h) && !Native.IsZoomed(h); }, 1500); }
                var area = Forms.Screen.FromHandle(h).WorkingArea;
                int half = area.Width / 2, x = how == "LEFT" ? area.X : area.X + half;
                // The invisible borders around a window are added, so the two meet in the middle.
                Native.Rect o;
                var v = Win.Box(h);
                Native.GetWindowRect(h, out o);
                int l = v.X - o.left, t = v.Y - o.top, rr = o.right - v.Right, b = o.bottom - v.Bottom;
                Native.SetWindowPos(h, IntPtr.Zero, x - l, area.Y - t, half + l + rr, area.Height + t + b, 0x0004 | 0x0040);
                Win.Activate(h);
                var got = Win.Box(h);
                return Math.Abs(got.X - x) < 40;
            }
        }
        throw new Refuse("Bilinmeyen istek.");
    }
}
