using System.Diagnostics;
using System.Text.Json.Nodes;
using CommunityToolkit.WinUI.Controls;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using StringDeck.Services;
using Windows.ApplicationModel.DataTransfer;
using Windows.Storage;
using Windows.Storage.Pickers;

namespace StringDeck.Pages;

/// <summary>Files for the phone, the USB cable, the browser version, smart home, Twitch chat and add-ons.</summary>
public sealed partial class ExtrasPage : Page
{
    readonly AgentLink _link = AgentLink.Instance;
    bool _loading;
    string? _folder;

    public ExtrasPage()
    {
        InitializeComponent();
        Loaded += (_, _) => { _link.Reply += OnReply; _link.StateChanged += Load; Load(); Scroll.Focus(FocusState.Programmatic); };
        Unloaded += (_, _) => { _link.Reply -= OnReply; _link.StateChanged -= Load; };
    }

    void Load()
    {
        var live = _link.State == LinkState.Live;
        foreach (var c in new Control[] { SendButton, WebButton, UsbToggle, UsbOpen, HomeOn, HomeOff, ChatButton, LookButton, FolderButton, ClaudeToggle }) c.IsEnabled = live;
        var address = WebAddress();
        WebCard.Description = address == null ? "For an iPhone or another PC on the same Wi-Fi."
            : $"For an iPhone or another PC on the same Wi-Fi: {address}  It asks for the pairing code once.";
        WebButton.IsEnabled = address != null;
        _loading = true;
        SendToCard.IsEnabled = _link.CanSendTo;
        SendToToggle.IsOn = _link.InSendTo;
        _loading = false;
        if (!live) return;
        _ = _link.Command("usb");
        _ = _link.Command("home");
        _ = _link.Command("claude");
        _ = _link.Command("plugins");
        // Asking to watch is how the channel is read; stop at once so nothing stays connected for this page.
        _ = _link.Command("chat_watch", new JsonObject { ["on"] = true });
        _ = _link.Command("chat_watch", new JsonObject { ["on"] = false });
    }

    string? WebAddress() => (_link.Welcome?["addresses"] as JsonArray)?.FirstOrDefault()?.ToString() is { Length: > 0 } ip ? $"http://{ip}:{_link.Port}" : null;

    void Say(string text, bool ok)
    {
        Bar.Severity = ok ? InfoBarSeverity.Success : InfoBarSeverity.Error;
        Bar.Message = text;
        Bar.IsOpen = true;
    }

    void OnReply(JsonObject msg)
    {
        switch (msg["type"]?.ToString())
        {
            case "result":
                var ok = msg["ok"]?.GetValue<bool>() == true;
                HomeOn.IsEnabled = _link.State == LinkState.Live;
                var text = msg["message"]?.ToString();
                if (msg["action"]?.ToString() is "send_files" or "usb_set" or "home" or "home_set" or "chat_set" or "plugins" or "plugin_set" or "claude_set" && !string.IsNullOrEmpty(text)) Say(text, ok);
                if (msg["action"]?.ToString() == "claude_set" && !ok) _ = _link.Command("claude");
                if (msg["action"]?.ToString() == "usb_set" && !ok) _ = _link.Command("usb");
                if (ok && msg["action"]?.ToString() == "home_set") { HomeToken.Password = ""; _ = _link.Command("home"); }
                break;
            case "claude_set":
                _loading = true;
                ClaudeToggle.IsOn = msg["on"]?.GetValue<bool>() == true;
                _loading = false;
                ClaudeCard.Description = msg["problem"]?.ToString() is { Length: > 0 } wrong ? wrong
                    : "When Claude Code asks for permission, the phone shows what it wants to do, with Allow and Deny."
                      + (msg["found"]?.GetValue<bool>() == false ? " Claude Code wasn't found on this PC." : "");
                break;
            case "usb":
                ShowUsb(msg);
                break;
            case "home":
                var set = msg["set"]?.GetValue<bool>() == true;
                var n = (msg["items"] as JsonArray)?.Count ?? 0;
                HomeState.Text = !set ? "Not connected" : n == 0 ? "Connected" : $"Connected, {n} things to switch";
                HomeOff.Visibility = set ? Visibility.Visible : Visibility.Collapsed;
                break;
            case "chat":
                if (ChatBox.FocusState == FocusState.Unfocused) ChatBox.Text = msg["channel"]?.ToString() ?? "";
                break;
            case "plugins":
                if (msg["folder"]?.ToString() is { Length: > 0 } folder) _folder = folder;
                ShowAddOns(msg["items"] as JsonArray ?? new JsonArray());
                break;
        }
    }

    // ---------- the USB cable

    bool _hasAdb = true;

    void ShowUsb(JsonObject m)
    {
        var on = m["on"]?.GetValue<bool>() == true;
        var busy = m["busy"]?.GetValue<bool>() == true;
        _hasAdb = m["adb"]?.GetValue<bool>() == true;
        _loading = true;
        UsbToggle.IsOn = on || busy;
        _loading = false;
        UsbToggle.IsEnabled = !busy;
        UsbRing.IsActive = busy;
        var phones = (m["phones"] as JsonArray ?? new JsonArray()).OfType<JsonObject>()
            .Select(p => (Name: p["name"]?.ToString() ?? "Phone", State: p["state"]?.ToString())).ToList();
        UsbOpen.Visibility = on && phones.Any(p => p.State is "ready" or "no_app") ? Visibility.Visible : Visibility.Collapsed;
        var (text, level) = busy ? ("Getting Google's USB tool…", InfoBarSeverity.Informational)
            : !on ? ("", InfoBarSeverity.Informational)
            : m["problem"]?.ToString() is { Length: > 0 } bad ? (bad + ".", InfoBarSeverity.Warning)
            : phones.Count == 0 ? ("Plug the phone in with a cable that carries data. The phone needs USB debugging once: Settings, About phone, tap Build number seven times. "
                + "Then System, Developer options, USB debugging.", InfoBarSeverity.Informational)
            : (string.Join("\n", phones.Select(p => p.State switch
            {
                "ready" => $"{p.Name} is ready. On the phone, choose Use the cable. Later it connects by itself when you plug it in.",
                "allow" => $"Look at the phone and allow USB debugging for this PC.",
                "no_app" => $"{p.Name} is plugged in, but String Deck isn't installed on it. Install the app, then click Open on phone.",
                _ => $"{p.Name} is getting ready. If this stays, unplug it and plug it in again.",
            })), phones.All(p => p.State == "ready") ? InfoBarSeverity.Success : InfoBarSeverity.Warning);
        UsbHelp.Message = text;
        UsbHelp.Severity = level;
        UsbHelp.IsOpen = text.Length > 0;
    }

    async void OnUsb(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        var on = UsbToggle.IsOn;
        if (on && !_hasAdb && await new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "Download Google's USB tool?",
            Content = "To talk to a phone over the cable, this PC needs Android SDK Platform-Tools from Google, about 8 MB. "
                + "String Deck downloads it from dl.google.com and keeps it in its own folder. Google's licence applies: developer.android.com/studio/terms",
            PrimaryButtonText = "Agree and download",
            CloseButtonText = "Cancel",
            DefaultButton = ContentDialogButton.Close,
        }.ShowAsync() != ContentDialogResult.Primary)
        {
            _loading = true;
            UsbToggle.IsOn = false;
            _loading = false;
            return;
        }
        _ = _link.Command("usb_set", new JsonObject { ["on"] = on, ["get"] = on && !_hasAdb });
    }

    async void OnClaude(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        var on = ClaudeToggle.IsOn;
        if (on && await new ContentDialog
        {
            XamlRoot = XamlRoot,
            Title = "Answer Claude Code from the phone?",
            Content = "Every phone paired with this PC can then allow what Claude Code asks for, and that can run any command on this PC.\n\n"
                + "String Deck adds two hooks to Claude Code's settings file (.claude\\settings.json in your user folder). Switching this off takes them out again. "
                + "If the phone doesn't answer within a minute, Claude Code asks on the PC as always.",
            PrimaryButtonText = "Switch on",
            CloseButtonText = "Cancel",
            DefaultButton = ContentDialogButton.Close,
        }.ShowAsync() != ContentDialogResult.Primary)
        {
            _loading = true;
            ClaudeToggle.IsOn = false;
            _loading = false;
            return;
        }
        _ = _link.Command("claude_set", new JsonObject { ["on"] = on });
    }

    void OnUsbOpen(object sender, RoutedEventArgs e) => _ = _link.Command("usb_set", new JsonObject { ["on"] = true });

    void ShowAddOns(JsonArray items)
    {
        AddOns.Children.Clear();
        foreach (var x in items.OfType<JsonObject>())
        {
            var file = x["file"]?.ToString() ?? "";
            var actions = string.Join(", ", (x["actions"] as JsonArray ?? new JsonArray()).Select(a => a?.ToString()));
            var toggle = new ToggleSwitch { IsOn = x["on"]?.GetValue<bool>() == true };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(toggle, x["name"]?.ToString() ?? file);
            toggle.Toggled += async (_, _) =>
            {
                if (_loading) return;
                if (toggle.IsOn && !await Trust(file))
                {
                    _loading = true;
                    toggle.IsOn = false;
                    _loading = false;
                    return;
                }
                _ = _link.Command("plugin_set", new JsonObject { ["file"] = file, ["on"] = toggle.IsOn });
            };
            AddOns.Children.Add(new SettingsCard
            {
                Header = x["name"]?.ToString() ?? file,
                Description = x["problem"]?.ToString() is { Length: > 0 } p ? p : actions.Length > 0 ? $"Keys can do: {actions}" : file,
                Content = toggle,
            });
        }
    }

    async Task<bool> Trust(string file) => await new ContentDialog
    {
        XamlRoot = XamlRoot,
        Title = $"Switch on {file}?",
        Content = "It is a program and can read, change and send anything you can on this PC. Switch it on only if you wrote it or trust who did.\n\nIf the file changes later, it goes off until you switch it on again.",
        PrimaryButtonText = "Switch on",
        CloseButtonText = "Cancel",
        DefaultButton = ContentDialogButton.Close,
    }.ShowAsync() == ContentDialogResult.Primary;

    // ---------- files

    void Send(IEnumerable<string> paths)
    {
        var list = new JsonArray(paths.Where(File.Exists).Select(p => (JsonNode)p).ToArray());
        if (list.Count == 0) Say("Folders can't be sent. Choose files, or zip the folder first.", false);
        else _ = _link.Command("send_files", new JsonObject { ["paths"] = list });
    }

    async void OnSend(object sender, RoutedEventArgs e)
    {
        var picker = new FileOpenPicker();
        picker.FileTypeFilter.Add("*");
        WinRT.Interop.InitializeWithWindow.Initialize(picker, WinRT.Interop.WindowNative.GetWindowHandle(App.Window));
        var files = await picker.PickMultipleFilesAsync();
        if (files.Count > 0) Send(files.Select(f => f.Path));
    }

    void OnDragOver(object sender, DragEventArgs e)
    {
        if (!e.DataView.Contains(StandardDataFormats.StorageItems) || _link.State != LinkState.Live) return;
        e.AcceptedOperation = DataPackageOperation.Copy;
        e.DragUIOverride.Caption = "Send to the phone";
    }

    async void OnDrop(object sender, DragEventArgs e)
    {
        if (!e.DataView.Contains(StandardDataFormats.StorageItems)) return;
        Send((await e.DataView.GetStorageItemsAsync()).Select(i => i.Path));
    }

    void OnSendTo(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        try { _link.InSendTo = SendToToggle.IsOn; }
        catch (Exception x) { Say($"Windows didn't allow that: {x.Message}", false); }
        _loading = true;
        SendToToggle.IsOn = _link.InSendTo;
        _loading = false;
    }

    // ---------- the rest

    void OnCopyWeb(object sender, RoutedEventArgs e)
    {
        var data = new DataPackage();
        data.SetText(WebAddress() ?? "");
        Clipboard.SetContent(data);
        Say("Address copied", true);
    }

    void OnHomeOn(object sender, RoutedEventArgs e)
    {
        if (HomeUrl.Text.Trim().Length == 0 || HomeToken.Password.Trim().Length == 0) { Say("Fill in the address and the token first.", false); return; }
        HomeOn.IsEnabled = false;
        _ = _link.Command("home_set", new JsonObject { ["url"] = HomeUrl.Text.Trim(), ["token"] = HomeToken.Password.Trim() });
    }

    void OnHomeOff(object sender, RoutedEventArgs e) => _ = _link.Command("home_set", new JsonObject { ["url"] = "" });

    void OnChat(object sender, RoutedEventArgs e) => _ = _link.Command("chat_set", new JsonObject { ["channel"] = ChatBox.Text.Trim() });

    void OnLookAgain(object sender, RoutedEventArgs e) => _ = _link.Command("plugins");

    void OnFolder(object sender, RoutedEventArgs e)
    {
        if (_folder == null) return;
        Directory.CreateDirectory(_folder);
        Process.Start(new ProcessStartInfo("explorer.exe", $"\"{_folder}\"") { UseShellExecute = true });
    }
}
