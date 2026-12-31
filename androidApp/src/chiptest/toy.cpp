// A stand-in for the 35B's engine (D169), for tests on a PC and on the emulator: the real keeper and the real server of the
// engine with Rick's private channel, but in place of the model a toy that "reads" the text and writes the words of a file.
// Started like the engine: toy GRAMS PLACES FLOOR serve DOOR, in a folder with toy.words (a reply of token numbers in every
// line, taken in turn). "crash" in a line ends the program there, as Android does when memory runs out; "slow" waits.
#include "keeper.h"
#include "serve.h"
#include <fcntl.h>
#include <fstream>
#include <sstream>

struct Toy {
    std::vector<int> all;
    uint32_t here = 0, line = 0;
    std::vector<std::string> words;
    size_t next = 0;
    uint32_t copies[8] = {};
    std::atomic<uint32_t> left{0};
    uint32_t at() const { return here; }
    const std::vector<int> &text() const { return all; }
    void forget() { all.clear(), here = 0; }
    void save(uint32_t copy) { copies[copy] = here; }
    void back(uint32_t copy) { here = copies[copy]; }
    int take() {
        if (next >= words.size())
            return 248046;
        const std::string one = words[next++];
        if (one == "crash")
            std::printf("the toy falls over\n"), _exit(9);
        if (one == "slow")
            return ::usleep(400000), take();
        return std::atoi(one.c_str());
    }
    int read(const std::vector<int> &ids, const std::function<void(uint32_t)> &told) {
        for (all = ids; here < ids.size(); here = std::min<size_t>(ids.size(), here + 128))
            told(here), ::usleep(2000);
        told(here), words.clear(), next = 0;
        std::ifstream f("toy.words");
        std::string one;
        for (uint32_t i = 0; std::getline(f, one); ++i)
            if (i == line) {
                std::istringstream some(one);
                for (std::string w; some >> w;)
                    words.push_back(w);
                break;
            }
        if (words.empty() && line)
            return line = 0, read(ids, told);
        ++line;
        // Which line is next outlives a restart, so a crash does not come again for ever.
        std::ofstream(std::string(std::getenv("OWN")) + "/toy.line") << line;
        const int first = take();
        return all.push_back(first), first;
    }
    std::vector<int> go() {
        std::vector<int> some;
        for (int i = 0; i < 3 && (some.empty() || some.back() != 248046); ++i)
            some.push_back(take());
        ::usleep(5000);
        here = all.size(), all.insert(all.end(), some.begin(), some.end()), here += some.size() - 1;
        return some;
    }
    void busy(bool) {}
    void like(const Taste &) {}
    void leave_room(uint32_t mib) { left = mib; }
    bool store(FILE *, const std::vector<uint32_t> &) { return false; }
    bool load(FILE *, const std::vector<uint32_t> &) { return false; }
};

int main(int argc, char **argv) {
    ::setvbuf(stdout, nullptr, _IONBF, 0);
    if (argc != 6)
        return 2;
    if (const char *life = std::getenv("LIFE"))
        std::thread([f = std::atoi(life)] {
            char c;
            for (ssize_t n; (n = ::read(f, &c, 1)) > 0 || (n < 0 && errno == EINTR);)
                ;
            if (f == 100) // The one with the model gives many gigabytes back first, so it leaves after the one that keeps the door.
                ::usleep(600000);
            ::_exit(0);
        }).detach();
    const std::string secret = std::getenv("SECRET") ? std::getenv("SECRET") : "", door = argv[5];
    const uint32_t context = std::getenv("CONTEXT") ? std::atoi(std::getenv("CONTEXT")) : 32768;
    if (std::getenv("KEEP")) {
        ::unsetenv("KEEP"), ::setenv("LIFE", "100", 1);
        static int life[2];
        if (::pipe2(life, O_CLOEXEC))
            return 1;
        const std::string inside = door + ".in";
        return Keeper{"{\"model\": \"Qwen4 35B A3B\", \"context\": " + std::to_string(context) + "}", secret, door, inside, [&] {
                          const pid_t p = ::fork();
                          if (!p)
                              ::dup2(life[0], 100), ::execl("/proc/self/exe", argv[0], argv[1], argv[2], argv[3], "serve", inside.c_str(), nullptr), ::_exit(127);
                          return p;
                      }}.run() ? 0 : 1;
    }
    ::usleep(700000); // The real one takes 15 seconds.
    static Toy toy;
    std::ifstream(std::string(std::getenv("OWN")) + "/toy.line") >> toy.line;
    static Serve<Toy> server{toy, "Qwen4 35B A3B", secret, context};
    server.idle = std::getenv("IDLE") ? std::atof(std::getenv("IDLE")) : 0;
    const bool good = server.run(door);
    std::printf("leaves\n"), ::_exit(good ? 0 : 1);
}
