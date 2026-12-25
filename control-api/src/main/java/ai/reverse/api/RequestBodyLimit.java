package ai.reverse.api;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Bounds actual streamed bytes before JSON binding, including chunked requests. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestBodyLimit extends OncePerRequestFilter {
    private static final int LIMIT=16384;
    protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws IOException,ServletException {
        if(READ_METHODS.contains(request.getMethod())){chain.doFilter(request,response);return;}
        if(request.getContentLengthLong()>LIMIT){reject(response);return;}
        byte[] body=request.getInputStream().readNBytes(LIMIT+1);if(body.length>LIMIT){reject(response);return;}
        chain.doFilter(new HttpServletRequestWrapper(request){
            public ServletInputStream getInputStream(){var input=new ByteArrayInputStream(body);return new ServletInputStream(){
                public int read(){return input.read();}
                public int read(byte[] bytes,int offset,int length){return input.read(bytes,offset,length);}
                public boolean isFinished(){return input.available()==0;}
                public boolean isReady(){return true;}
                public void setReadListener(ReadListener listener){throw new IllegalStateException("ASYNC_REQUEST_BODY_UNSUPPORTED");}
            };}
            public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(getInputStream(),StandardCharsets.UTF_8));}
        },response);
    }
    private static final java.util.Set<String> READ_METHODS=java.util.Set.of("GET","HEAD","OPTIONS");
    private void reject(HttpServletResponse response)throws IOException {
        response.setStatus(413);response.setContentType("application/json");response.setHeader("Cache-Control","no-store");response.setHeader("Connection","close");response.setHeader("X-Content-Type-Options","nosniff");
        response.getWriter().write("{\"code\":\"REQUEST_TOO_LARGE\",\"message\":\"Request body exceeds 16 KiB\",\"traceId\":\""+UUID.randomUUID()+"\",\"details\":{}}");
    }
}
