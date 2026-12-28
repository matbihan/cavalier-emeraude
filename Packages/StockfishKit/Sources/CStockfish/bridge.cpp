// Pont entre Stockfish et l'application : le moteur lit std::cin et écrit std::cout.
// On remplace leurs tampons par deux files protégées, ce qui évite de détourner
// les descripteurs stdin/stdout du processus.

#include "include/CStockfish.h"

#include <condition_variable>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <iostream>
#include <mutex>
#include <streambuf>
#include <string>
#include <thread>

#include "stockfish/bitboard.h"
#include "stockfish/misc.h"
#include "stockfish/position.h"
#include "stockfish/tune.h"
#include "stockfish/uci.h"

namespace {

class LineQueue {
   public:
    void push(std::string line) {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            lines_.push_back(std::move(line));
        }
        cv_.notify_one();
    }

    // Bloque jusqu'à la prochaine ligne. Renvoie false si la file est fermée et vide.
    bool pop(std::string& out) {
        std::unique_lock<std::mutex> lock(mutex_);
        cv_.wait(lock, [this] { return !lines_.empty() || closed_; });
        if (lines_.empty())
            return false;
        out = std::move(lines_.front());
        lines_.pop_front();
        return true;
    }

    void close() {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            closed_ = true;
        }
        cv_.notify_all();
    }

   private:
    std::mutex              mutex_;
    std::condition_variable cv_;
    std::deque<std::string> lines_;
    bool                    closed_ = false;
};

LineQueue commands;
LineQueue output;

class InputBuf: public std::streambuf {
   protected:
    int_type underflow() override {
        if (!commands.pop(current_))
            return traits_type::eof();
        current_.push_back('\n');
        setg(current_.data(), current_.data(), current_.data() + current_.size());
        return traits_type::to_int_type(*gptr());
    }

   private:
    std::string current_;
};

class OutputBuf: public std::streambuf {
   protected:
    int_type overflow(int_type ch) override {
        if (ch != traits_type::eof())
            append(static_cast<char>(ch));
        return ch;
    }

    std::streamsize xsputn(const char* s, std::streamsize n) override {
        for (std::streamsize i = 0; i < n; ++i)
            append(s[i]);
        return n;
    }

   private:
    void append(char c) {
        std::lock_guard<std::mutex> lock(mutex_);
        if (c == '\n') {
            output.push(std::move(pending_));
            pending_.clear();
        } else {
            pending_.push_back(c);
        }
    }

    std::mutex  mutex_;
    std::string pending_;
};

std::once_flag startFlag;

void run_engine() {
    static InputBuf  inputBuf;
    static OutputBuf outputBuf;
    std::cin.rdbuf(&inputBuf);
    std::cout.rdbuf(&outputBuf);

    using namespace Stockfish;

    std::cout << engine_info() << std::endl;

    Bitboards::init();
    Position::init();

    static char  name[] = "stockfish";
    static char* argv[] = {name, nullptr};
    {
        UCIEngine uci(1, argv);
        Tune::init(uci.engine_options());
        uci.loop();
    }
    output.close();
}

}  // namespace

void sf_start(void) {
    std::call_once(startFlag, [] { std::thread(run_engine).detach(); });
}

void sf_send(const char* line) { commands.push(std::string(line)); }

char* sf_read_line(void) {
    std::string line;
    if (!output.pop(line))
        return nullptr;
    return strdup(line.c_str());
}
